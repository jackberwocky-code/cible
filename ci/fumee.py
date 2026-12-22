# Tests principaux lancés par GitHub AVANT chaque compilation de l'APK (v126, audit v123 ; v127 : moteur contre références indépendantes ;
# v130 : tests de l'audit du 19/12/2026 sur sources indépendantes, ci/audit_ci.py).
# Si un seul échoue, la compilation s'arrête : aucune nouvelle version n'est publiée.
# L'appli (index.html + opencv/ + peerjs/) est servie depuis le dépôt ; tout autre site est bloqué (météo simulée).
import json, os, re, sys, mimetypes
from playwright.sync_api import sync_playwright

RACINE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
BASE = 'http://appli.test/'
R = []
def ok(c, m):
    R.append(bool(c)); print(('OK     ' if c else 'ÉCHEC  ') + m, flush=True)
METEO = {'current': {'temperature_2m': 9, 'relative_humidity_2m': 70, 'surface_pressure': 1001, 'wind_speed_10m': 3, 'wind_direction_10m': 200, 'time': '2026-12-02T15:00'}}
APPV = re.search(r"APPV='(v\d+)'", open(os.path.join(RACINE, 'index.html'), encoding='utf-8').read()).group(1)

def servir(route):
    u = route.request.url
    if u.startswith(BASE):
        chemin = u[len(BASE):].split('?')[0] or 'index.html'
        fp = os.path.realpath(os.path.join(RACINE, chemin))
        if fp.startswith(RACINE) and os.path.isfile(fp):
            return route.fulfill(path=fp, content_type=mimetypes.guess_type(fp)[0] or 'application/octet-stream')
        return route.fulfill(status=404, body='')
    if 'api.open-meteo.com' in u:
        return route.fulfill(body=json.dumps(METEO), content_type='application/json')
    return route.abort()

def ouvrir(b, mode=None, lang='fr', attendre=1500):
    c = b.new_context(viewport={'width': 412, 'height': 900}, permissions=['geolocation', 'camera'], geolocation={'latitude': 48.85, 'longitude': 2.35})
    c.route('**/*', servir)
    pg = c.new_page(); pg._E = []
    pg.on('pageerror', lambda e: pg._E.append(str(e)[:200]))
    pg.on('dialog', lambda d: d.accept())
    pg.goto(BASE + 'index.html', wait_until='domcontentloaded')
    pg.evaluate("l=>{localStorage.clear();localStorage.setItem('deLang',l)}", lang)
    pg.reload(wait_until='domcontentloaded'); pg.wait_for_timeout(800)
    if mode:
        pg.evaluate("m=>{try{entrer()}catch(e){};choixMode(m)}", mode)
    pg.wait_for_timeout(attendre)
    return c, pg

with sync_playwright() as P:
    b = P.chromium.launch(args=['--use-fake-device-for-media-stream', '--use-fake-ui-for-media-stream'])
    # 1. démarrage, mode tireur
    c, pg = ouvrir(b, 'tir')
    ok(pg.evaluate('APPV') == APPV and APPV in pg.title(), 'démarrage : version %s, titre « %s »' % (APPV, pg.title()))
    ok(pg.evaluate("typeof Peer==='function'"), 'PeerJS présent dans l\'appli (peerjs/peerjs.min.js)')
    ok(not pg._E and pg.evaluate('jErrLire().length') == 0, 'aucune erreur au démarrage %s' % (pg._E[:2] or pg.evaluate('jErrLire().map(x=>x.m)')))
    pg.wait_for_function('cvE&&(cvE.pret||cvE.err)', timeout=120000)
    ok(pg.evaluate('cvE.pret'), 'OpenCV officiel chargé (%s ms)' % pg.evaluate('cvE.ms'))
    ok(pg.evaluate('CALIBRES.filter(c=>!MUNITIONS.some(m=>m.cal===c[0])).map(c=>c[0])') == [] and pg.evaluate('MUNITIONS.every(m=>CALIBRES.some(c=>c[0]===m.cal))'), 'bibliothèque (v139, demande de Flo) : chacun des %d calibres de la fiche arme a ses munitions' % pg.evaluate('CALIBRES.length'))
    ok(pg.evaluate('MUNITIONS.length') >= 230 and pg.evaluate("MUNITIONS.every(m=>m.cal&&m.marque&&m.src)"), 'bibliothèque de munitions : %d références avec leur source' % pg.evaluate('MUNITIONS.length'))
    for t in ['c', 'k', 'm', 'p']:
        pg.evaluate("t=>tab(t)", t); pg.wait_for_timeout(150)
    ok(not pg._E, 'les 4 onglets s\'ouvrent sans erreur')
    with pg.expect_download() as d:
        pg.evaluate("telechargerManuel('fr')")
    ok(d.value.suggested_filename.endswith('.html'), 'manuel téléchargeable (%s)' % d.value.suggested_filename)
    # 1 bis (v127). moteur contre des références INDÉPENDANTES de l'appli (tables standard recoupées, Runge-Kutta 4, vecteurs publiés)
    REF = json.load(open(os.path.join(RACINE, 'ci', 'references.json'), encoding='utf-8'))
    MREF = open(os.path.join(RACINE, 'ci', 'moteur_ref.js'), encoding='utf-8').read()
    for c_, m_ in pg.evaluate("(REF)=>{" + MREF + "\nreturn verifierMoteur(REF)}", REF):
        ok(c_, 'moteur : ' + m_)
    # 2. apprentissage : calcul direct et travailleur donnent le même résultat
    r = pg.evaluate("""async()=>{const w={id:'wf',name:'F',sh:5,zero:100,unit:'MOA',click:.25,bl:61,zc:{T:15,P:1013,RH:50,cross:0,date:'2026-01-01',aid:'af'}};db.w.push(w);lidCourant(w);zidCourant(w);
      const a={id:'af',wid:'wf',name:'FA',wt:168,mod:'G7',bc:.218,v0:800,groups:[]};db.a.push(a);let s=5;const R=()=>{s=(s*16807)%2147483647;return s/2147483647};
      for(let k=0;k<20;k++)for(const d of [200,300])a.groups.push({id:'f'+k+d,date:new Date(Date.parse('2026-01-05T10:00:00Z')+k*7*864e5).toISOString(),wid:'wf',lid:w.lid,zid:w.zid,d,n:5,size:4,T:5+R()*15,P:1005,RH:60,wxV:R()*5,wxDir:R()*360,az:180,src:'meteo',loc:db.l[0].id,clV:0,clH:0,dx:R()*2-1,dy:-R()*6});
      fitAll(db);const sans=l=>JSON.stringify(Object.assign({},l,{updated:null}));const S=sans(a.learn);a.learn=null;asyncAppr.force=true;let fini=false;recalculerAppr(()=>{fini=true});const t0=Date.now();while(!fini&&Date.now()-t0<20000)await new Promise(r=>setTimeout(r,25));asyncAppr.force=null;
      const x=(S.match(/-?\\d+\\.?\\d*(e-?\\d+)?/g)||[]).map(Number),y=(sans(a.learn).match(/-?\\d+\\.?\\d*(e-?\\d+)?/g)||[]).map(Number);let mx=0;for(let i=0;i<x.length;i++)mx=Math.max(mx,Math.abs(x[i]-y[i])/Math.max(1,Math.abs(x[i])));
      return{fini,vOk:!!(a.learn&&a.learn.vOk),mx,n:x.length===y.length}}""")
    ok(r['fini'] and r['vOk'] and r['n'] and r['mx'] < 1e-6, 'apprentissage : travailleur = calcul direct (écart %.1e), vitesse apprise' % r['mx'])
    # 3. sauvegarde et base du téléphone
    pg.evaluate('store()'); pg.wait_for_timeout(2200)
    ok(pg.evaluate("idbGet('balDB').then(m=>m===JSON.stringify(db))"), 'données recopiées dans la base du téléphone')
    o = pg.evaluate('donneesSauvegarde(new Date())')
    ok(o['type'] == 'sauvegarde' and json.loads(o['cles']['balDB'])['a'][-1]['id'] == 'af', 'sauvegarde complète')
    ok(not pg._E and pg.evaluate('jErrLire().length') == 0, 'aucune erreur pendant ces essais %s' % (pg._E[:2] or pg.evaluate('jErrLire().map(x=>x.m)')))
    c.close()
    # 4. sans caméra : un réglage validé est appris
    c, pg = ouvrir(b, 'sans')
    r = pg.evaluate("""()=>{const w={id:'ws',name:'S',sh:5,zero:100,unit:'MOA',click:.25};db.w.push(w);const a={id:'as',wid:'ws',name:'SA',wt:168,mod:'G7',bc:.218,v0:800,groups:[]};db.a.push(a);store();
      refresh('ws','as');$('sD').value=300;majSans();const n0=a.groups.length;try{validerReglage(true)}catch(e){return{err:String(e)}}return{n:a.groups.length-n0}}""")
    pg.wait_for_timeout(500)
    ok(r.get('n') == 1 and not pg._E, 'sans caméra : « C\'est le bon réglage » enregistre le réglage %s' % r)
    c.close()
    # 5. téléphone caméra (caméra simulée) et anglais
    c, pg = ouvrir(b, 'cam', attendre=2500)
    ok(not pg._E, 'mode téléphone caméra : démarrage sans erreur %s' % pg._E[:2])
    c.close()
    c, pg = ouvrir(b, 'tir', lang='en')
    ok(not pg._E and pg.evaluate('jErrLire().length') == 0 and pg.evaluate("document.documentElement.lang") == 'en', 'anglais : démarrage sans erreur')
    c.close()
    # 6 (v130). audit du 19/12/2026 : bibliothèque contre les fabricants, moteur, atmosphère, vent, stabilité, unités, cibles, statistiques,
    # apprentissage sur séries simulées hors de l'appli, déclinaison (NOAA, DIRCAM), sauvegarde v91 ; corrections v130 dans l'appli
    sys.path.insert(0, os.path.join(RACINE, 'ci'))
    from audit_ci import tests_audit, tests_v130
    c, pg = ouvrir(b, 'tir')
    tests_v130(pg, ok)
    tests_audit(pg, ok, os.path.join(RACINE, 'ci'))
    ok(not pg._E, 'aucune erreur pendant les tests de l\'audit %s' % pg._E[:2])
    c.close()
    b.close()
print('TOTAL %d/%d' % (sum(R), len(R)))
sys.exit(0 if all(R) else 1)
