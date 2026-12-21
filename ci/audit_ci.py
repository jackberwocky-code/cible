# Tests de l'audit du 19/12/2026 (sources indépendantes de l'appli), appelés par ci/fumee.py (bloc « 1 ter », v130).
# Fichiers : ci/references_audit.json (valeurs de référence), ci/audit_ref.js (comparaisons), ci/series_apprentissage.json (séries simulées
# hors de l'appli, vérité Runge-Kutta 4), ci/sauvegarde_v91.json + ci/sauvegarde_v91_attendu.json (sauvegarde exportée par la v91).
# v130 : corrections livrées → tous les tests sont actifs ; tests_v130 vérifie aussi les corrections dans l'appli elle-même.
# Peut aussi tourner seul pour essai local : python3 audit_ci.py /chemin/vers/index.html
import json, os, sys

def tests_audit(pg, ok, dossier):
    REF = json.load(open(os.path.join(dossier, 'references_audit.json'), encoding='utf-8'))
    SER = json.load(open(os.path.join(dossier, 'series_apprentissage.json'), encoding='utf-8'))
    JS = open(os.path.join(dossier, 'audit_ref.js'), encoding='utf-8').read()
    for c_, m_, actif in pg.evaluate("([REF,SER])=>{" + JS + "\nreturn verifierAudit(REF,SER)}", [REF, SER]):
        if actif: ok(c_, 'audit : ' + m_)
        else: print(('PRÊT✓  ' if c_ else 'PRÊT   ') + 'audit (après correction) : ' + m_, flush=True)
    # données : une sauvegarde de la v91 se restaure sans rien perdre ni changer
    att = json.load(open(os.path.join(dossier, 'sauvegarde_v91_attendu.json'), encoding='utf-8'))['seme']
    txt = open(os.path.join(dossier, 'sauvegarde_v91.json'), encoding='utf-8').read()
    pg.evaluate("async t=>{const f=new File([t],'s.json',{type:'application/json'});await importerDonnees(f)}", txt); pg.wait_for_timeout(2500)
    lu = pg.evaluate("""()=>{const w=db.w.find(x=>x.id=='wAudit'),a=db.a.find(x=>x.id=='aAudit'),l=(db.l||[]).find(x=>x.id=='lAudit');let calc=null;
      try{const p=predict(w,a,{T:15,P:1013,RH:50,wxV:0,wxDir:0,az:0,src:'man',manV:0,manH:0},300);calc=isFinite(p.cm)}catch(e){calc=false}return{w,a,l:!!l,calc}}""")
    pb = []
    if not lu['w'] or not lu['a']: pb.append('arme ou munition absente')
    else:
        pb += ['arme.%s' % k for k, v in att['w'].items() if lu['w'].get(k) != v]
        pb += ['munition.%s' % k for k, v in att['a'].items() if lu['a'].get(k) != v]
        G = {g['id']: g for g in lu['a'].get('groups') or []}
        for g in att['groupes']:
            h = G.get(g['id'])
            if not h: pb.append('groupement %s perdu' % g['id']); continue
            pb += ['%s.%s' % (g['id'], k) for k, v in g.items() if h.get(k) != v]
    if not lu['l']: pb.append('lieu absent')
    ok(not pb and lu['calc'], 'audit : sauvegarde de la v91 restaurée à l\'identique (%d groupements, calcul à 300 m possible)%s' % (len(att['groupes']), (' — ÉCARTS : ' + ', '.join(pb[:8])) if pb else ''))

def tests_v130(pg, ok):
    r = pg.evaluate("""async()=>{const o={};
      const m=MUNITIONS.find(x=>x.ref==='2314372'),a={id:'aB',name:'RMS',wt:40,mod:'G1',bc:.132,v0:330,groups:[],biblio:{marque:m.marque,nom:m.nom,ref:m.ref}};
      const r=bibCorrection(a);o.bib=!!(r&&r.ch[0]&&r.ch[0].k==='bc'&&r.ch[0].mod==='G1'&&Math.abs(r.ch[0].bc-.110)<1e-9);
      a.bc=.125;o.bibManuel=bibCorrection(a)===null;
      const f=MUNITIONS.find(x=>x.ref==='GM223M');o.modG1=bibModRetenu(f)==='G1'&&f.g7!=null&&!!f.bc_note;
      const g=MUNITIONS.find(x=>x.ref==='GPX11');o.gpx11=g.v0===842&&!!g.v0_note;
      lsSet('balWx',Object.assign({},lsGet('balWx',{})||{},{elev:300}));$('cL').value='';$('cP').value=1015;o.mer=pressionMer();
      o.merTxt=!!($('chModal')&&!$('chModal').hidden&&/979/.test($('chModal').textContent));if(o.mer)choixFait(1);
      $('cP').value=978;o.stand=!pressionMer();
      const cv=document.createElement('canvas');cv.width=1200;cv.height=900;const x=cv.getContext('2d');x.fillStyle='#ddd';x.fillRect(0,0,1200,900);
      const av=lastIm;lastIm=cv;banqueCorrection('ajout',{x:300,y:200,src:'m'});lastIm=av;await new Promise(r=>setTimeout(r,900));
      const B=await banqueTout();o.banque=B.some(e=>e.verdict==='correction'&&e.correction==='ajout'&&!!e.photo);
      o.decl=declinaison(48.85,2.35,2026.97);o.arr=arrClic(-2.5)===-3&&arrClic(2.5)===3;
      o.son=sosAir(15,1013.25,0)===331.3*Math.sqrt(1+15/273.15)&&sosAir(30,1013.25,80)-sosAir(30,1013.25,0)>1.5;
      o.ver=[...document.querySelectorAll('.aver,#sub,#fVer')].map(e=>e.textContent);
      {const f=mesuresZero,w={zid:'z1',click:.25,unit:'MOA'},mk=(j,y)=>({zid:'z1',j,y,sd:.15});
       mesuresZero=()=>[mk('2026-12-01',.6),mk('2026-12-01',.6),mk('2026-12-02',-.1),mk('2026-12-02',-.1)];const r1=alerteZero(w,{},[]);
       mesuresZero=()=>[mk('2026-12-01',.5),mk('2026-12-01',.5),mk('2026-12-02',.5),mk('2026-12-02',.5)];const r2=alerteZero(w,{},[]);mesuresZero=f;
       o.zero=!!(r1&&!r1.ok&&r2&&r2.ok)}
      o.boucle=detecter&&/deCamMajEssai[\s\S]{0,400}ENAPPLI/.test(document.documentElement.innerHTML);
      o.focus=/nL<\.85\*n1/.test(pointFocus.toString())&&!/serait-il loin/.test(pointFocus.toString());
      o.sans137=typeof finSerieSans==='function'&&/nM=Math\.max\(1,Math\.min\(99/.test(validerReglage.toString())&&!!document.querySelector('#tabReg .molette[data-for=sD]');
      o.raf=!rafalesFortes({v:5,g:9})&&rafalesFortes({v:3,g:9})&&!rafalesFortes({v:2,g:4.5});
      {const src=detecter.toString()+impactsReactif.toString()+verifierCV.toString();o.hr=HR_FEUILLE>=4032&&HR_MAXPX>=9e6&&FLUIDE_C.includes('REAC_FUS');
       o.v134=src.includes("why==='pas de changement'")&&/trop&&nTirsOn\(\)&&R0\.L\.length\)\{L=R0\.L;[\s\S]{0,400}impactsReactif\(/.test(src)&&src.includes('inkB')&&!src.includes('out.length>secuImpacts()?[]')}
      return o}""")
    ok(r['bib'] and r['bibManuel'], 'bibliothèque corrigée : proposée à une munition copiée avant (RWS Rifle Match S → G1 0,110), rien si la valeur a été modifiée à la main')
    ok(r['modG1'] and r['gpx11'], 'bibliothèque : modèle de la table du fabricant (Federal GM223M → G1), vitesse à la bouche GGG GPX11 842 m/s, avec leur explication')
    ok(r['mer'] and r['merTxt'] and r['stand'], 'pression : 1015 hPa tapés pour un stand à 300 m → avertissement et ≈ 979 hPa proposés ; 978 hPa acceptés')
    ok(len(r['ver']) >= 3 and all(v.startswith(pg.evaluate('APPV')) for v in r['ver']), 'version affichée partout (accueil, en-tête, pied de page) = %s : %s' % (pg.evaluate('APPV'), r['ver']))
    ok(r['zero'], 'alerte zéro (v133) : une mesure par jour, incertitude élargie par la dispersion entre jours — deux jours qui se contredisent (+0,6 / −0,1 MOA) n\'alertent plus, deux jours concordants (+0,5) alertent')
    ok(r['hr'], 'pleine définition (v134, demande de Flo) : la feuille n\'est plus réduite à 1300 px, ni par le téléphone caméra ni par l\'analyse')
    ok(r['v134'], 'détection réactive (v134, séance du 20/12 : 11 → 27 vrais impacts sur 35) : point sans changement écarté, réactif cherché même si « trop de changements », photo pâle ramenée sur la référence, plus de rejet en bloc')
    ok(r['boucle'], 'mise à jour du téléphone caméra (v135, audit v134) : dans l\'appli Android, plus de rechargement en boucle ; dans la page, un seul essai par version')
    ok(r['focus'], 'mise au point (v136, audit v134) : netteté après blocage mesurée comme avant ; blocage moins net que l\'autofocus → autofocus rendu ; plus de « caméra loin »')
    ok(r['sans137'], 'mode sans caméra (v137, demande de Flo) : Début / Fin de série, nombre de munitions réel, roulette de distance')
    ok(r['raf'], 'vent irrégulier (v131) : rafales ≥ 2 × le vent moyen et 3 m/s de plus (1,8 × ne suffit plus : Open-Meteo surestime le rapport, 1,79 contre 1,53 mesuré à Déols)')
    ok(r['banque'], 'banque d\'images : une correction à la main est gardée, marquée « correction »')
    ok(r['decl'] is not None and 1.3 < r['decl'] < 2.6 and r['arr'] and r['son'], 'boussole : déclinaison à Paris %.2f° Est (DIRCAM Villacoublay : 2°) ; clics arrondis symétriquement ; son : air sec inchangé + humidité' % (r['decl'] or 0))

if __name__ == '__main__':
    from playwright.sync_api import sync_playwright
    INDEX = sys.argv[1] if len(sys.argv) > 1 else '/home/claude/cible/index.html'
    RAC = os.path.dirname(INDEX); BASE = 'http://appli.test/'; H = os.path.dirname(os.path.abspath(__file__)); R = []
    def ok(c, m): R.append(bool(c)); print(('OK     ' if c else 'ÉCHEC  ') + m, flush=True)
    def servir(route):
        u = route.request.url
        if u.startswith(BASE):
            fp = os.path.realpath(os.path.join(RAC, u[len(BASE):].split('?')[0] or 'index.html'))
            return route.fulfill(path=fp) if fp.startswith(RAC) and os.path.isfile(fp) else route.fulfill(status=404, body='')
        return route.abort()
    with sync_playwright() as P:
        b = P.chromium.launch(); c = b.new_context(viewport={'width': 412, 'height': 900}); c.route('**/*', servir)
        pg = c.new_page(); E = []; pg.on('pageerror', lambda e: E.append(str(e)[:200])); pg.on('dialog', lambda d: d.accept())
        pg.goto(BASE + 'index.html', wait_until='domcontentloaded'); pg.evaluate("localStorage.clear()"); pg.reload(wait_until='domcontentloaded'); pg.wait_for_timeout(1500)
        tests_v130(pg, ok)
        tests_audit(pg, ok, H)
        ok(not E, 'aucune erreur pendant les tests d\'audit %s' % E[:2])
        b.close()
    print('TOTAL %d/%d' % (sum(R), len(R))); sys.exit(0 if all(R) else 1)
