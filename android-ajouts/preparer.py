# Réglages du projet Android généré par « npx cap add android » (lancé par GitHub à chaque compilation) :
# permissions caméra et localisation, écran toujours allumé, numéro de version tiré de index.html, signature avec la clé chiffrée du dépôt.
import os,re,sys
V=int(os.environ['V'])
def maj(p,f):
    t=open(p,encoding='utf-8').read();n=f(t)
    if n==t:sys.exit('rien changé dans '+p)
    open(p,'w',encoding='utf-8').write(n)
M='android/app/src/main/AndroidManifest.xml'
maj(M,lambda t:t.replace('</manifest>','    <uses-permission android:name="android.permission.CAMERA" />\n    <uses-feature android:name="android.hardware.camera" android:required="false" />\n</manifest>') if 'permission.CAMERA' not in t else t+' ')
# v116 : localisation pour « Météo ici » (la WebView de Capacitor demande ces permissions à Android au 1er appel de la position)
maj(M,lambda t:t.replace('</manifest>','    <uses-permission android:name="android.permission.ACCESS_COARSE_LOCATION" />\n    <uses-permission android:name="android.permission.ACCESS_FINE_LOCATION" />\n    <uses-feature android:name="android.hardware.location.gps" android:required="false" />\n</manifest>') if 'ACCESS_FINE_LOCATION' not in t else t+' ')
# v117 : photos enregistrées dans Documents/Distant Eye ; Android 10 et avant : permission d'écriture et stockage « ancien »
maj(M,lambda t:t.replace('</manifest>','    <uses-permission android:name="android.permission.WRITE_EXTERNAL_STORAGE" android:maxSdkVersion="29" />\n</manifest>') if 'WRITE_EXTERNAL_STORAGE' not in t else t+' ')
maj(M,lambda t:t.replace('<application','<application android:requestLegacyExternalStorage="true"',1) if 'requestLegacyExternalStorage' not in t else t+' ')
G='android/app/build.gradle'
def gradle(t):
    t=re.sub(r'versionCode \d+','versionCode %d'%V,t)
    t=re.sub(r'versionName "[^"]*"','versionName "v%d"'%V,t)
    sign='''    signingConfigs {
        release {
            storeFile file("distanteye.jks")
            storePassword System.getenv("DE_CLE")
            keyAlias "distanteye"
            keyPassword System.getenv("DE_CLE")
        }
    }
    buildTypes {'''
    t=t.replace('    buildTypes {',sign,1)
    t=re.sub(r'(release \{\s*\n\s*minifyEnabled false)',r'\1\n            signingConfig signingConfigs.release',t,1)
    if 'signingConfig signingConfigs.release' not in t:sys.exit('bloc release introuvable dans build.gradle')
    return t
maj(G,gradle)
A=[os.path.join(r,f) for r,_,F in os.walk('android/app/src/main/java') for f in F if f=='MainActivity.java'][0]
def act(t):
    t=t.replace('import com.getcapacitor.BridgeActivity;','import com.getcapacitor.BridgeActivity;\nimport android.os.Bundle;\nimport android.view.WindowManager;\nimport android.view.View;\nimport android.view.ViewGroup;\nimport android.graphics.Color;\nimport androidx.core.graphics.Insets;\nimport androidx.core.view.ViewCompat;\nimport androidx.core.view.WindowCompat;\nimport androidx.core.view.WindowInsetsCompat;')
    return re.sub(r'public class MainActivity extends BridgeActivity \{\s*\}','''public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(DECameraPlugin.class); // module caméra natif (étape 2)
        super.onCreate(savedInstanceState);
        // écran toujours allumé (téléphone caméra posé au stand, téléphone tireur entre deux tirs)
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        // la page ne passe plus sous la barre de notifications ni sous la barre de navigation :
        // marges = hauteur exacte des barres du téléphone, fond sombre de l'accueil derrière, icônes des barres en clair
        getWindow().getDecorView().setBackgroundColor(Color.parseColor("#06040d"));
        WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView()).setAppearanceLightStatusBars(false);
        WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView()).setAppearanceLightNavigationBars(false);
        final View web = getBridge().getWebView();
        ViewCompat.setOnApplyWindowInsetsListener(web, (v, ins) -> {
            Insets b = ins.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
            lp.setMargins(b.left, b.top, b.right, b.bottom);
            v.setLayoutParams(lp);
            return WindowInsetsCompat.CONSUMED;
        });
        ViewCompat.requestApplyInsets(web);
    }
}''',t)
maj(A,act)
# icône (logo Distant Eye) et écran de démarrage : les images de android-ajouts/res remplacent celles de Capacitor
import shutil,glob
RES='android/app/src/main/res'
for f in glob.glob(RES+'/drawable*/splash.png'):os.remove(f)   # remplacé par drawable/splash.xml (fond + logo)
for f in glob.glob(RES+'/mipmap-*/ic_launcher*'):os.remove(f)
shutil.copytree('android-ajouts/res',RES,dirs_exist_ok=True)
# module caméra natif (Java) à côté de MainActivity
shutil.copytree('android-ajouts/java','android/app/src/main/java',dirs_exist_ok=True)
print('module caméra natif ajouté')
print('icône et écran de démarrage Distant Eye en place')
print('Android prêt : version v%d'%V)
