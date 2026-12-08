package fr.distanteye.app;

// Module caméra natif de Distant Eye (étape 2 de l'appli Android).
// La page utilise la caméra comme dans Chrome (flux vidéo, réglages, photo) ; dans l'appli, natif.js renvoie ces appels ici :
//  - liste : tous les objectifs arrière, y compris les objectifs physiques d'une caméra « logique » (grand-angle, principal, télé)
//  - demarrer / arreter : aperçu vidéo envoyé à la page en images JPEG (événement « image »)
//  - regler : mise au point (auto, ou distance en mètres), luminosité (compensation d'exposition), zoom, point visé
//  - photo : vraie photo du capteur, pleine définition, avec les mêmes réglages, enregistrée dans le cache de l'appli

import android.Manifest;
import android.content.Context;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.MeteringRectangle;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Base64;
import android.util.Range;
import android.util.Rational;
import android.util.Size;
import android.util.SizeF;
import android.view.Surface;
import android.view.WindowManager;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;

@CapacitorPlugin(name = "DECamera", permissions = { @Permission(strings = { Manifest.permission.CAMERA }, alias = "camera") })
public class DECameraPlugin extends Plugin {
    private HandlerThread fil;
    private Handler h;
    private CameraManager cm;
    private CameraDevice dev;
    private CameraCaptureSession ses;
    private ImageReader apercu, jpeg;
    private CameraCharacteristics car;
    private String camId, physId;
    private int sensorOri = 90;
    private Rect actif;
    private volatile long dernier = 0;
    private int fpsMax = 10, qualite = 70;
    // réglages en cours
    private Float focusDpt = null;        // null = mise au point automatique continue ; sinon distance en dioptries (unité de l'objectif)
    private boolean afUnique = false;     // mise au point automatique ponctuelle (puis blocage)
    private PluginCall afEnCours = null, demarrageEnCours = null;
    private int evPas = 0;
    private float zoom = 1f;
    private Float pointX = null, pointY = null, zoneL = null, zoneH = null; // point visé (centre) et taille de la zone (fractions de l'image affichée)
    private int[] derniereZone = null;
    private PluginCall photoEnCours = null;
    private int ouvertureN = 0;

    @Override
    public void load() {
        cm = (CameraManager) getContext().getSystemService(Context.CAMERA_SERVICE);
        fil = new HandlerThread("DECamera");
        fil.start();
        h = new Handler(fil.getLooper());
    }

    // ---------- permission ----------
    private boolean autorise(PluginCall call, String suite) {
        if (getPermissionState("camera") == PermissionState.GRANTED) return true;
        requestPermissionForAlias("camera", call, suite);
        return false;
    }
    @PermissionCallback
    private void apresPermListe(PluginCall call) { if (getPermissionState("camera") == PermissionState.GRANTED) liste(call); else call.reject("Accès à la caméra refusé"); }
    @PermissionCallback
    private void apresPermDemarrer(PluginCall call) { if (getPermissionState("camera") == PermissionState.GRANTED) demarrer(call); else call.reject("Accès à la caméra refusé"); }

    // ---------- objectifs ----------
    private JSObject decrire(String id, String phys, CameraCharacteristics c) {
        JSObject o = new JSObject();
        o.put("id", id);
        o.put("phys", phys == null ? "" : phys);
        float[] f = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
        SizeF cap = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
        float focale = f != null && f.length > 0 ? f[0] : 0f;
        o.put("focale", focale);
        if (cap != null && focale > 0) {
            double diag = Math.sqrt(cap.getWidth() * cap.getWidth() + cap.getHeight() * cap.getHeight());
            o.put("eq35", Math.round(focale * 43.27 / diag)); // focale équivalente 24×36
        }
        Float mf = c.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
        o.put("mapMin", mf == null ? 0 : mf); // dioptries ; 0 = mise au point fixe
        int[] ap = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
        boolean logique = false;
        if (ap != null) for (int a : ap) if (a == CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA) logique = true;
        o.put("logique", logique);
        return o;
    }

    @PluginMethod
    public void liste(PluginCall call) {
        if (!autorise(call, "apresPermListe")) return;
        try {
            JSArray L = new JSArray();
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics c = cm.getCameraCharacteristics(id);
                Integer face = c.get(CameraCharacteristics.LENS_FACING);
                if (face == null || face != CameraCharacteristics.LENS_FACING_BACK) continue;
                L.put(decrire(id, null, c));
                if (Build.VERSION.SDK_INT >= 28) {
                    Set<String> ph = c.getPhysicalCameraIds();
                    for (String p : ph) {
                        try { L.put(decrire(id, p, cm.getCameraCharacteristics(p))); } catch (Exception e) { /* objectif caché */ }
                    }
                }
            }
            JSObject r = new JSObject();
            r.put("cameras", L);
            call.resolve(r);
        } catch (Exception e) { call.reject("Liste des objectifs impossible : " + e.getMessage()); }
    }

    // ---------- démarrage / arrêt ----------
    private int rotationAffichage() {
        try {
            int r = ((WindowManager) getContext().getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay().getRotation();
            return r == Surface.ROTATION_90 ? 90 : r == Surface.ROTATION_180 ? 180 : r == Surface.ROTATION_270 ? 270 : 0;
        } catch (Exception e) { return 0; }
    }
    private int rotation() { return (sensorOri - rotationAffichage() + 360) % 360; }

    private static Size choisir(Size[] S, int lmax, boolean grand) {
        Size best = null;
        for (Size s : S) {
            int w = Math.max(s.getWidth(), s.getHeight()), hh = Math.min(s.getWidth(), s.getHeight());
            if (grand) { if (best == null || (long) w * hh > (long) best.getWidth() * best.getHeight()) best = s; continue; }
            if (Math.abs((double) w / hh - 16.0 / 9) > .02 || w > lmax) continue;
            if (best == null || w > Math.max(best.getWidth(), best.getHeight())) best = s;
        }
        if (best == null && !grand) for (Size s : S) { if (best == null || Math.abs(s.getWidth() - lmax) < Math.abs(best.getWidth() - lmax)) best = s; }
        return best;
    }

    @PluginMethod
    public void demarrer(PluginCall call) {
        if (!autorise(call, "apresPermDemarrer")) return;
        final String id = call.getString("id", null), ph = call.getString("phys", "");
        final int lmax = call.getInt("largeur", 1280);
        fpsMax = call.getInt("fps", 10);
        qualite = call.getInt("qualite", 70);
        h.post(() -> {
            if (demarrageEnCours != null && demarrageEnCours != call) { try { demarrageEnCours.reject("Ouverture remplacée par une plus récente"); } catch (Exception x) {} demarrageEnCours = null; }
            fermer();
            try {
                String cid = id;
                if (cid == null || cid.isEmpty()) {
                    for (String x : cm.getCameraIdList()) { Integer f = cm.getCameraCharacteristics(x).get(CameraCharacteristics.LENS_FACING); if (f != null && f == CameraCharacteristics.LENS_FACING_BACK) { cid = x; break; } }
                }
                camId = cid;
                physId = ph == null || ph.isEmpty() ? null : ph;
                car = cm.getCameraCharacteristics(physId != null ? physId : camId);
                CameraCharacteristics cl = cm.getCameraCharacteristics(camId);
                Integer so = car.get(CameraCharacteristics.SENSOR_ORIENTATION);
                sensorOri = so == null ? 90 : so;
                actif = car.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
                StreamConfigurationMap m = car.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                if (m == null) m = cl.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                Size sa = choisir(m.getOutputSizes(ImageFormat.YUV_420_888), lmax, false);
                Size sj = choisir(m.getOutputSizes(ImageFormat.JPEG), 0, true);
                apercu = ImageReader.newInstance(sa.getWidth(), sa.getHeight(), ImageFormat.YUV_420_888, 3);
                jpeg = ImageReader.newInstance(sj.getWidth(), sj.getHeight(), ImageFormat.JPEG, 2);
                apercu.setOnImageAvailableListener(this::imageApercu, h);
                jpeg.setOnImageAvailableListener(this::imagePhoto, h);
                focusDpt = null; afUnique = false; evPas = 0; zoom = 1f; pointX = null; pointY = null;
                final int n = ++ouvertureN;
                demarrageEnCours = call;
                final Size fa = sa, fj = sj;
                cm.openCamera(camId, new CameraDevice.StateCallback() {
                    @Override public void onOpened(CameraDevice d) {
                        if (n != ouvertureN) { d.close(); try { call.reject("Ouverture remplacée par une plus récente"); } catch (Exception x) {} return; }
                        dev = d;
                        try { session(call, fa, fj); } catch (Exception e) { call.reject("Session caméra impossible : " + e.getMessage()); }
                    }
                    @Override public void onDisconnected(CameraDevice d) { d.close(); if (dev == d) dev = null; notifyListeners("fin", new JSObject()); }
                    @Override public void onError(CameraDevice d, int err) { d.close(); if (dev == d) dev = null; JSObject o = new JSObject(); o.put("erreur", err); notifyListeners("fin", o); try { call.reject("Caméra : erreur " + err); } catch (Exception x) {} }
                }, h);
            } catch (SecurityException e) { call.reject("Accès à la caméra refusé"); }
            catch (Exception e) { call.reject("Caméra impossible à ouvrir : " + e.getMessage()); }
        });
    }

    private void session(PluginCall call, Size sa, Size sj) throws CameraAccessException {
        List<Surface> surf = Arrays.asList(apercu.getSurface(), jpeg.getSurface());
        CameraCaptureSession.StateCallback cb = new CameraCaptureSession.StateCallback() {
            @Override public void onConfigured(CameraCaptureSession s) {
                ses = s;
                try { repeter(); } catch (Exception e) { call.reject("Aperçu impossible : " + e.getMessage()); return; }
                JSObject r = new JSObject();
                r.put("largeur", sa.getWidth()); r.put("hauteur", sa.getHeight());
                r.put("photoLargeur", sj.getWidth()); r.put("photoHauteur", sj.getHeight());
                r.put("rotation", rotation());
                r.put("caps", capacites());
                if (demarrageEnCours == call) demarrageEnCours = null;
                call.resolve(r);
            }
            @Override public void onConfigureFailed(CameraCaptureSession s) { call.reject("Configuration de la caméra refusée (objectif non utilisable ainsi)"); }
        };
        if (Build.VERSION.SDK_INT >= 28) {
            List<OutputConfiguration> oc = new ArrayList<>();
            for (Surface s : surf) { OutputConfiguration o = new OutputConfiguration(s); if (physId != null) o.setPhysicalCameraId(physId); oc.add(o); }
            Executor ex = r -> h.post(r);
            dev.createCaptureSession(new SessionConfiguration(SessionConfiguration.SESSION_REGULAR, oc, ex, cb));
        } else {
            dev.createCaptureSession(surf, cb, h);
        }
    }

    private JSObject capacites() {
        JSObject c = new JSObject();
        Float mf = car.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
        JSArray fm = new JSArray();
        if (mf != null && mf > 0) { fm.put("manual"); fm.put("continuous");
            JSObject fd = new JSObject(); fd.put("min", 1.0 / mf); fd.put("max", -1); fd.put("step", 0.01); c.put("focusDistance", fd); }
        c.put("focusMode", fm);
        Range<Integer> ev = car.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE);
        Rational st = car.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP);
        if (ev != null && st != null && ev.getUpper() > ev.getLower()) {
            JSObject e = new JSObject(); double s = st.doubleValue();
            e.put("min", ev.getLower() * s); e.put("max", ev.getUpper() * s); e.put("step", s); c.put("exposureCompensation", e);
        }
        JSObject z = new JSObject(); z.put("min", zoomMin()); z.put("max", zoomMax()); z.put("step", 0.1); c.put("zoom", z);
        String cal = "?";
        Integer k = car.get(CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION);
        if (k != null) cal = k == CameraMetadata.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_CALIBRATED ? "calibrée" : k == CameraMetadata.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_APPROXIMATE ? "approximative" : "non calibrée";
        c.put("calibration", cal);
        return c;
    }
    private float zoomMin() {
        if (Build.VERSION.SDK_INT >= 30 && physId == null) { Range<Float> r = car.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE); if (r != null) return Math.max(1f, r.getLower()); }
        return 1f;
    }
    private float zoomMax() {
        if (Build.VERSION.SDK_INT >= 30 && physId == null) { Range<Float> r = car.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE); if (r != null) return r.getUpper(); }
        Float m = car.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM); return m == null ? 1f : m;
    }

    // réglages communs à l'aperçu et à la photo
    private void appliquer(CaptureRequest.Builder b) {
        b.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
        b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
        b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, evPas);
        if (afUnique) b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO);
        else if (focusDpt == null) b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
        else {
            b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF);
            Float mf = car.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
            float dpt = Math.max(0f, focusDpt);
            if (mf != null) dpt = Math.min(dpt, mf);
            b.set(CaptureRequest.LENS_FOCUS_DISTANCE, dpt);
        }
        float z = Math.max(zoomMin(), Math.min(zoomMax(), zoom));
        if (Build.VERSION.SDK_INT >= 30 && physId == null && car.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE) != null) b.set(CaptureRequest.CONTROL_ZOOM_RATIO, z);
        else if (actif != null && z > 1.001f) {
            int w = Math.round(actif.width() / z), hh = Math.round(actif.height() / z), x = actif.left + (actif.width() - w) / 2, y = actif.top + (actif.height() - hh) / 2;
            b.set(CaptureRequest.SCALER_CROP_REGION, new Rect(x, y, x + w, y + hh));
        }
        if (pointX != null && actif != null) {
            // point donné dans l'image affichée (tournée) → repère du capteur
            float u = pointX, v = pointY, su, sv; int r = rotation();
            if (r == 90) { su = v; sv = 1 - u; } else if (r == 270) { su = 1 - v; sv = u; } else if (r == 180) { su = 1 - u; sv = 1 - v; } else { su = u; sv = v; }
            // taille de la zone : celle demandée (la feuille), sinon 1/8 de l'image ; image affichée tournée de 90° → largeur et hauteur échangées
            float zl = zoneL != null ? zoneL : .125f, zh = zoneH != null ? zoneH : .125f;
            if (r == 90 || r == 270) { float tmp = zl; zl = zh; zh = tmp; }
            int rw = Math.max(16, Math.round(Math.min(1f, zl) * actif.width())), rh = Math.max(16, Math.round(Math.min(1f, zh) * actif.height()));
            int cx = actif.left + Math.round(su * actif.width()), cy = actif.top + Math.round(sv * actif.height());
            int x0 = Math.max(actif.left, Math.min(actif.right - rw, cx - rw / 2)), y0 = Math.max(actif.top, Math.min(actif.bottom - rh, cy - rh / 2));
            derniereZone = new int[] { x0, y0, rw, rh, actif.width(), actif.height() };
            MeteringRectangle[] mr = { new MeteringRectangle(x0, y0, rw, rh, MeteringRectangle.METERING_WEIGHT_MAX - 1) };
            Integer naf = car.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF), nae = car.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE);
            if (naf != null && naf > 0) b.set(CaptureRequest.CONTROL_AF_REGIONS, mr);
            if (nae != null && nae > 0) b.set(CaptureRequest.CONTROL_AE_REGIONS, mr);
        }
    }
    private void repeter() throws CameraAccessException {
        if (dev == null || ses == null) return;
        CaptureRequest.Builder b = dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
        b.addTarget(apercu.getSurface());
        appliquer(b);
        ses.setRepeatingRequest(b.build(), null, h);
    }

    @PluginMethod
    public void arreter(PluginCall call) { h.post(() -> { fermer(); call.resolve(); }); }

    private void fermer() {
        ouvertureN++;
        try { if (ses != null) ses.close(); } catch (Exception e) {}
        try { if (dev != null) dev.close(); } catch (Exception e) {}
        try { if (apercu != null) apercu.close(); } catch (Exception e) {}
        try { if (jpeg != null) jpeg.close(); } catch (Exception e) {}
        ses = null; dev = null; apercu = null; jpeg = null;
    }

    @Override
    protected void handleOnDestroy() { fermer(); if (fil != null) fil.quitSafely(); }

    // ---------- réglages ----------
    @PluginMethod
    public void regler(PluginCall call) {
        final JSObject d = call.getData();
        h.post(() -> {
            try {
                if (d.has("focus")) { Object f = d.get("focus"); if (f == null || "auto".equals(String.valueOf(f)) || JSObject.NULL.equals(f)) focusDpt = null; else { double v = d.getDouble("focus"); focusDpt = v <= 0 ? 0f : (float) (1.0 / v); } afUnique = false; }
                if (d.has("dpt")) { focusDpt = (float) Math.max(0, d.getDouble("dpt")); afUnique = false; }
                if (d.has("ev")) {
                    Rational st = car.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP); Range<Integer> ev = car.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE);
                    if (st != null && ev != null) evPas = Math.max(ev.getLower(), Math.min(ev.getUpper(), (int) Math.round(d.getDouble("ev") / st.doubleValue())));
                }
                if (d.has("zoom")) zoom = (float) d.getDouble("zoom");
                if (d.has("x") && d.has("y")) { pointX = (float) d.getDouble("x"); pointY = (float) d.getDouble("y"); }
                if (d.has("point") && !d.optBoolean("point", true)) { pointX = null; pointY = null; }
                repeter();
                JSObject r = new JSObject(); r.put("focus", focusDpt == null ? "auto" : String.valueOf(focusDpt)); r.put("dpt", focusDpt == null ? -1 : focusDpt); r.put("ev", evPas); r.put("zoom", zoom);
                call.resolve(r);
            } catch (Exception e) { call.reject("Réglage refusé : " + e.getMessage()); }
        });
    }

    // ---------- mise au point automatique ponctuelle, puis blocage ----------
    // l'autofocus du téléphone fait le point sur le point visé (méthode fiable, celle de l'appareil photo de Samsung) ; la distance
    // trouvée est relue et gardée : la mise au point ne bouge plus ensuite (tirs, lumière qui change, etc.)
    @PluginMethod
    public void autofocus(PluginCall call) {
        final float x = call.getFloat("x", .5f), y = call.getFloat("y", .5f), zl = call.getFloat("l", .125f), zh = call.getFloat("h", .125f);
        h.post(() -> {
            if (dev == null || ses == null) { call.reject("Caméra fermée"); return; }
            if (afEnCours != null) { try { afEnCours.reject("Remplacée"); } catch (Exception e) {} }
            afEnCours = call; pointX = x; pointY = y; zoneL = zl; zoneH = zh; afUnique = true; focusDpt = null;
            final long t0 = System.currentTimeMillis();
            CameraCaptureSession.CaptureCallback suivi = new CameraCaptureSession.CaptureCallback() {
                @Override public void onCaptureCompleted(CameraCaptureSession s, CaptureRequest rq, TotalCaptureResult res) {
                    if (afEnCours != call) return;
                    Integer st = res.get(android.hardware.camera2.CaptureResult.CONTROL_AF_STATE);
                    Float fd = res.get(android.hardware.camera2.CaptureResult.LENS_FOCUS_DISTANCE);
                    boolean fini = st != null && (st == CameraMetadata.CONTROL_AF_STATE_FOCUSED_LOCKED || st == CameraMetadata.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED);
                    boolean trop = System.currentTimeMillis() - t0 > 4000;
                    if (!fini && !trop) return;
                    afEnCours = null; afUnique = false; focusDpt = fd != null ? fd : focusDpt;
                    try { repeter(); } catch (Exception e) {}
                    JSObject o = new JSObject();
                    o.put("ok", st != null && st == CameraMetadata.CONTROL_AF_STATE_FOCUSED_LOCKED);
                    o.put("etat", st == null ? -1 : st); o.put("dpt", focusDpt == null ? -1 : focusDpt); o.put("delai", System.currentTimeMillis() - t0);
                    // zone réellement visée, en fractions du capteur (contrôle : doit tomber sur la feuille)
                    if (derniereZone != null) try { JSArray z = new JSArray(); for (int k = 0; k < 4; k++) z.put(derniereZone[k] / (double) (k % 2 == 0 ? derniereZone[4] : derniereZone[5])); o.put("zoneCapteur", z); o.put("rotation", rotation()); } catch (Exception e) { /* contrôle seulement */ }
                    call.resolve(o);
                }
            };
            try {
                CaptureRequest.Builder b = dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                b.addTarget(apercu.getSurface()); appliquer(b);
                ses.setRepeatingRequest(b.build(), suivi, h);
                b.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START);
                ses.capture(b.build(), suivi, h);
            } catch (Exception e) { afEnCours = null; afUnique = false; call.reject("Mise au point impossible : " + e.getMessage()); }
            h.postDelayed(() -> { if (afEnCours == call) { afEnCours = null; afUnique = false; try { repeter(); } catch (Exception e) {} call.reject("Pas de mise au point en 5 s"); } }, 5000);
        });
    }

    // ---------- aperçu : YUV → JPEG → page ----------
    private void imageApercu(ImageReader r) {
        Image im = null;
        try {
            im = r.acquireLatestImage();
            if (im == null) return;
            long t = System.currentTimeMillis();
            if (t - dernier < 1000 / Math.max(1, fpsMax)) return;
            dernier = t;
            int w = im.getWidth(), hh = im.getHeight();
            byte[] nv21 = versNV21(im);
            im.close(); im = null;
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            new YuvImage(nv21, ImageFormat.NV21, w, hh, null).compressToJpeg(new Rect(0, 0, w, hh), qualite, o);
            JSObject e = new JSObject();
            e.put("d", Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP));
            e.put("l", w); e.put("h", hh); e.put("r", rotation()); e.put("t", t);
            notifyListeners("image", e);
        } catch (Exception e) { /* image sautée */ }
        finally { if (im != null) im.close(); }
    }

    private static byte[] versNV21(Image im) {
        int w = im.getWidth(), hh = im.getHeight();
        byte[] out = new byte[w * hh * 3 / 2];
        Image.Plane[] p = im.getPlanes();
        ByteBuffer y = p[0].getBuffer(); int ys = p[0].getRowStride(), yp = p[0].getPixelStride(), k = 0;
        for (int j = 0; j < hh; j++) for (int i = 0; i < w; i++) out[k++] = y.get(j * ys + i * yp);
        ByteBuffer u = p[1].getBuffer(), v = p[2].getBuffer(); int us = p[1].getRowStride(), up = p[1].getPixelStride(), vs = p[2].getRowStride(), vp = p[2].getPixelStride();
        for (int j = 0; j < hh / 2; j++) for (int i = 0; i < w / 2; i++) { out[k++] = v.get(j * vs + i * vp); out[k++] = u.get(j * us + i * up); }
        return out;
    }

    // ---------- photo pleine définition ----------
    @PluginMethod
    public void photo(PluginCall call) {
        h.post(() -> {
            if (dev == null || ses == null) { call.reject("Caméra fermée"); return; }
            if (photoEnCours != null) { call.reject("Photo déjà en cours"); return; }
            try {
                photoEnCours = call;
                CaptureRequest.Builder b = dev.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
                b.addTarget(jpeg.getSurface());
                appliquer(b);
                b.set(CaptureRequest.JPEG_ORIENTATION, rotation());
                b.set(CaptureRequest.JPEG_QUALITY, (byte) Math.max(50, Math.min(100, call.getInt("qualite", 95))));
                ses.capture(b.build(), new CameraCaptureSession.CaptureCallback() {
                    @Override public void onCaptureCompleted(CameraCaptureSession s, CaptureRequest rq, TotalCaptureResult res) {
                        Float fd = res.get(android.hardware.camera2.CaptureResult.LENS_FOCUS_DISTANCE);
                        if (fd != null) dernierFocus = fd;
                    }
                }, h);
                h.postDelayed(() -> { if (photoEnCours == call) { photoEnCours = null; call.reject("Pas de photo du capteur en 6 s"); } }, 6000);
            } catch (Exception e) { photoEnCours = null; call.reject("Photo impossible : " + e.getMessage()); }
        });
    }
    private Float dernierFocus = null;
    private void imagePhoto(ImageReader r) {
        Image im = null;
        try {
            im = r.acquireLatestImage();
            if (im == null) return;
            PluginCall c = photoEnCours; photoEnCours = null;
            ByteBuffer bb = im.getPlanes()[0].getBuffer(); byte[] by = new byte[bb.remaining()]; bb.get(by);
            int w = im.getWidth(), hh = im.getHeight();
            im.close(); im = null;
            if (c == null) return;
            File f = new File(getContext().getCacheDir(), "de_photo_" + System.currentTimeMillis() + ".jpg");
            try (FileOutputStream o = new FileOutputStream(f)) { o.write(by); }
            // ménage : on ne garde que les 5 dernières photos dans le cache
            File[] L = getContext().getCacheDir().listFiles((dir, n) -> n.startsWith("de_photo_"));
            if (L != null && L.length > 5) { Arrays.sort(L); for (int i = 0; i < L.length - 5; i++) L[i].delete(); }
            JSObject o = new JSObject();
            o.put("chemin", "file://" + f.getAbsolutePath()); o.put("largeur", w); o.put("hauteur", hh); o.put("rotation", rotation());
            o.put("taille", by.length);
            if (dernierFocus != null) o.put("dioptries", dernierFocus);
            c.resolve(o);
        } catch (Exception e) { PluginCall c = photoEnCours; photoEnCours = null; if (c != null) c.reject("Photo illisible : " + e.getMessage()); }
        finally { if (im != null) im.close(); }
    }
}
