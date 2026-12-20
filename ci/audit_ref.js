// Audit du 19/12/2026 : tests permanents contre des références INDÉPENDANTES de l'appli (ci/references_audit.json).
// Chaque résultat : [réussi, message, actif]. actif = false : test prêt, compté seulement quand la correction est livrée (après le « Go »).
// Tourne dans la page (ci/fumee.py) ou dans Node (lancer_local.js) : il utilise les fonctions globales de l'appli.
function verifierAudit(REF,SERIES){
 const R=[],ok=(c,m,actif)=>R.push([!!c,m,actif!==false]),IN=.0254,f2=x=>(+x).toFixed(2),clic=d=>.25*moaCm(d);
 // 1) bibliothèque : chaque valeur publiée par le fabricant reprise à l'identique
 const cle=m=>m.marque+'|'+(m.ref||m.nom);const M=new Map(MUNITIONS.map(m=>[cle(m),m]));
 let nb=0;const faux=[];
 for(const e of REF.bibliotheque.refs){if(e.statut=='introuvable')continue;const m=M.get(cle(e));if(!m){faux.push(cle(e)+' absente');continue}nb++;
  for(const [k,v] of Object.entries(e.attendu)){const x=m[k]??null;if(!(x===v||(x!=null&&v!=null&&Math.abs(x-v)<1e-9)))faux.push(cle(e)+' '+k+' '+x+' (publié '+v+')')}}
 ok(!faux.length,'bibliothèque : '+nb+' références identiques aux valeurs publiées par le fabricant'+(faux.length?' — ÉCARTS : '+faux.slice(0,6).join(' ; '):''));
 for(const e of REF.bibliotheque.refs)if(e.correction){const m=M.get(cle(e))||{};const mA=m.mod||(m.g7!=null?'G7':m.g1!=null?'G1':m.ra4!=null?'RA4':'G1');const pb=Object.entries(e.correction).filter(([k,v])=>k==='modele'?mA!==v:(typeof v==='number'&&m[k]!=null?Math.abs(m[k]-v)>1e-9:m[k]!==v));
  ok(!pb.length,'bibliothèque : '+cle(e)+' corrigée ('+Object.entries(e.correction).map(([k,v])=>k+' = '+v).join(', ')+')'+(pb.length?' — encore '+pb.map(([k])=>k+' = '+m[k]).join(', '):''),e.correction_actif)}
 // 2) tables de tir des fabricants
 const icao={T:15,P:1013.25,RH:0};
 for(const c of REF.tables_fabricant.cas){const w={sh:c.sh,zero:c.zero,zc:icao},a={bc:c.bc,mod:c.mod,v0:c.v0};let pire=0,dp=0;
  for(const [d,pub] of c.lignes){const e=Math.abs((pathRel(w,a,icao,d,c.v0,c.v0).cm-pub)/clic(d));if(e>pire){pire=e;dp=d}}
  ok(pire<=c.tol_clic,'table du fabricant '+c.nom+' : écart maximal '+f2(pire)+' clic (à '+dp+' m), tolérance '+c.tol_clic,c.actif)}
 // 2 bis) le modèle et le BC que l'appli prend dans la bibliothèque reproduisent la table de vitesses du fabricant
 {const modApp=m=>m.mod||(m.g7!=null?'G7':m.g1!=null?'G1':m.ra4!=null?'RA4':'G1');let n=0;const faux=[];
  for(const c of REF.bc_tables.cas){const m=M.get(c.marque+'|'+(c.ref||c.nom));if(!m){faux.push([c,'absente',c.actif]);continue}
   const mod=modApp(m),bc=mod==='G7'?m.g7:mod==='RA4'?m.ra4:m.g1,bon=mod===c.modele&&bc!=null&&Math.abs(bc/c.bc-1)<=c.tol;
   if(c.actif){n++;if(!bon)faux.push([c,mod+' '+bc,true])}else ok(bon,'table du fabricant : '+c.marque+' '+(c.ref||c.nom)+' → '+c.modele+' '+c.bc+' (appli : '+mod+' '+bc+')',false)}
  const fa=faux.filter(x=>x[2]);ok(!fa.length,'tables du fabricant : '+n+' munitions dont le BC de l\'appli reproduit la table à 2 % près'+(fa.length?' — ÉCARTS : '+fa.map(x=>x[0].marque+' '+(x[0].ref||x[0].nom)+' '+x[1]+' (table '+x[0].modele+' '+x[0].bc+')').join(' ; '):''))}
 // 3) atmosphère : CIPM-2007 et Cramer
 {const A=REF.atmosphere_cipm;let pr=0,ps=0;for(const g of A.grille){pr=Math.max(pr,Math.abs(rhoAir(g.T,g.P,g.RH)/g.rho_cipm-1)*100);ps=Math.max(ps,Math.abs(sosAir(g.T,g.P,g.RH)-g.son_cramer))}
  ok(pr<=A.tol_rho_pct,'densité de l\'air contre CIPM-2007 ('+A.grille.length+' conditions) : écart maximal '+pr.toFixed(3)+' %');
  ok(ps<=A.tol_son_ms,'vitesse du son contre Cramer : écart maximal '+ps.toFixed(2)+' m/s (tolérance '+A.tol_son_ms+')');
  ok(ps<=A.tol_son_ms_apres,'vitesse du son avec l\'humidité : écart maximal '+ps.toFixed(2)+' m/s (tolérance '+A.tol_son_ms_apres+')',A.actif_apres)}
 // 4) direction du vent
 {const pb=[];for(const c of REF.vent.cas){const th=relAng(c.de,c.az),k=compsOf(1,th),h=clockOf(th);
   if(h!==c.heure||Math.abs(k.cross-c.travers)>1e-3||Math.abs(k.head-c.face)>1e-3)pb.push('tir '+c.az+'°, vent de '+c.de+'° : '+h+' h, travers '+f2(k.cross)+', face '+f2(k.head))}
  ok(!pb.length,'vent « venant de », heures et composantes : '+REF.vent.cas.length+' cas'+(pb.length?' — ÉCARTS : '+pb.join(' ; '):''))}
 // 5) stabilité, dérive gyroscopique, Coriolis
 {const S=REF.stabilite;for(const c of S.cas){const sg=stabG({tw:c.tw,cal:c.cal},{wt:c.wt,v0:c.v},{T:c.T,P:c.P},c.v),e=sg/c.sg-1;
   ok(Math.abs(e)<=c.tol,'stabilité Miller '+c.nom+' : '+f2(sg)+' (publié '+c.sg+', '+(e>=0?'+':'')+Math.round(e*100)+' %)');
   /* v130 : avec la vraie longueur publiée par Miller (len_cal calibres), la règle doit retrouver ses valeurs */
   const sL=stabG({tw:c.tw,cal:c.cal},{wt:c.wt,v0:c.v,lenMm:c.len_cal*c.cal*25.4},{T:c.T,P:c.P},c.v),eL=sL/c.sg-1;
   ok(Math.abs(eL)<=c.tol_apres,'stabilité Miller '+c.nom+' avec la longueur de balle ('+c.len_cal+' calibres) : '+f2(sL)+', écart '+(eL>=0?'+':'')+Math.round(eL*100)+' % (tolérance '+Math.round(c.tol_apres*100)+' %)')}
  const c=S.cas[0],sF=stabG({tw:c.tw,cal:c.cal},{wt:c.wt,v0:c.v},{T:(-10-32)/1.8,P:c.P},c.v),s0=stabG({tw:c.tw,cal:c.cal},{wt:c.wt,v0:c.v},{T:15,P:c.P},c.v);
  ok(Math.abs(sF/s0-S.rapport_froid.attendu)<=S.rapport_froid.tol,'stabilité, effet du froid ('+S.rapport_froid.nom+') : '+(sF/s0).toFixed(3)+' (Miller '+S.rapport_froid.attendu+')')}
 {const g=REF.derive_gyro.cas,w={tw:g.tw,cal:g.cal,twD:'D',sh:g.sh,zero:g.zero,zc:icao},a={wt:g.wt,v0:g.v0,bc:g.bc,mod:g.mod},p=pathRel(w,a,icao,g.d,g.v0,g.v0),
   cm=deriveGyro(w,a,icao,g.d,p.t,p.tz,g.v0),gi=deriveGyro(Object.assign({},w,{twD:'G'}),a,icao,g.d,p.t,p.tz,g.v0),x=Math.abs(cm)/2.54;
  ok(x>=g.min_in&&x<=g.max_in&&Math.sign(cm)===-Math.sign(gi),'dérive gyroscopique Litz 175 gr à 1000 yd : '+x.toFixed(1)+' in (publié '+g.min_in+' à '+g.max_in+'), sens inversé avec un pas à gauche')}
 {const g=REF.coriolis.cas,w={tw:g.tw,cal:g.cal,twD:'D',sh:g.sh,zero:g.zero,zc:icao},a={wt:g.wt,v0:g.v0,bc:g.bc,mod:g.mod},C=az=>coriolis(w,a,Object.assign({},icao,{lat:g.lat,az}),g.d);
  const n=C(0),e=C(90),o=C(270),h=Math.abs(n.h)/2.54;
  ok(h>=g.h_min_in&&h<=g.h_max_in&&n.h>0,'Coriolis 45° N à 1000 yd : '+h.toFixed(1)+' in vers la droite (publié '+g.h_min_in+' à '+g.h_max_in+')');
  ok(e.v>0&&o.v<0&&Math.abs(n.v)<Math.abs(e.v)/10,'Eötvös : plus haut vers l\'est ('+f2(e.v/2.54)+' in), plus bas vers l\'ouest ('+f2(o.v/2.54)+' in), rien vers le nord')}
 // 6) unités
 {const U=REF.unites;ok(Math.abs(moaCm(100)-U.moa_cm_100m)<=U.tol&&Math.abs(unitCm({unit:'MRAD'},100)-U.mrad_cm_100m)<=U.tol,'unités : 1 MOA à 100 m = '+moaCm(100).toFixed(4)+' cm (vrai '+U.moa_cm_100m+'), 1 mrad à 100 m = '+unitCm({unit:'MRAD'},100)+' cm')}
 // 7) cibles
 {const C=REF.cibles,c50=CIBLES_DEFAUT.find(t=>t.id=='c50'),hu=CIBLES_DEFAUT.filter(t=>/A3/.test(t.name));
  ok(c50&&Math.abs(c50.zones[0].d-C.c50.visuel_cm)<=C.c50.tol_cm&&c50.w>=C.c50.feuille_min_cm&&c50.w<=C.c50.feuille_max_cm&&c50.h>=C.c50.feuille_min_cm&&c50.h<=C.c50.feuille_max_cm,'cible C50 : visuel '+(c50&&c50.zones[0].d)+' cm (ISSF 20), feuille '+(c50&&c50.w)+' × '+(c50&&c50.h)+' cm');
  ok(hu.length>0&&hu.every(t=>Math.abs(t.w-C.a3.w)<=C.a3.tol&&Math.abs(t.h-C.a3.h)<=C.a3.tol),'cibles A3 : '+hu.map(t=>t.w+' × '+t.h).join(', ')+' cm (ISO 216 : 42 × 29,7)')}
 // 8) statistiques de groupement
 {const S=REF.statistiques,E=S.es_sur_sigma;const a=[],b=[];
  for(const [n,v] of Object.entries(E)){const x=kES(+n);if(Math.abs(x/v-1)>S.tol)a.push(n+' tirs '+x.toFixed(3)+' ('+v+')');
   if(+n<=10&&typeof KES_N!=='undefined'){const y=KES_N[+n];if(Math.abs(y/v-1)>S.tol)b.push(n+' tirs '+y+' ('+v+')')}}
  ok(!a.length,'indice de précision : facteurs taille → dispersion à 1 % près pour 2 à 40 tirs'+(a.length?' — ÉCARTS : '+a.join(' ; '):''));
  ok(!b.length&&typeof KES_N!=='undefined','apprentissage : mêmes facteurs à 1 % près'+(b.length?' — ÉCARTS : '+b.join(' ; '):''));
  const q=qualite({groups:[1,2,3,4,5].map(()=>({d:100,n:5,size:5,src:'man',manV:0,manH:0}))}),att=55/Math.sqrt(20);
  ok(Math.abs(q.inc/att-1)<=S.indice_pm_pct.tol_rel,'indice : « ± '+Math.round(q.inc)+' % » pour 5 groupements de 5 (attendu ≈ '+Math.round(att)+' %)',S.indice_pm_pct.actif)}
 // 9) apprentissage sur des séries simulées hors de l'appli (vérité : moteur Runge-Kutta 4)
 if(SERIES){const res={};for(const run of SERIES.series){const r=apprendreSerie(run,SERIES);(res[run.scen]=res[run.scen]||[]).push(r)}
  const cov=(L,k)=>L.filter(x=>x.sV>0&&Math.abs(x.V-x.VT)<=k*x.sV).length/L.length,rms=(L,k)=>Math.sqrt(L.reduce((s,x)=>s+x[k]*x[k],0)/L.length);
  const A=res.A||[],Bs=res.B||[],D=res.D||[],E=res.E||[];
  ok(A.length&&cov(A,2)>=.90,'apprentissage, cas conforme au modèle : '+Math.round(cov(A,2)*100)+' % des séries à moins de 2 incertitudes de la vraie vitesse (au moins 90 %)');
  ok(E.length&&E.reduce((s,x)=>s+x.blRej,0)/E.reduce((s,x)=>s+x.bl,0)>=.95,'apprentissage : '+Math.round(E.reduce((s,x)=>s+x.blRej,0)/Math.max(1,E.reduce((s,x)=>s+x.bl,0))*100)+' % des groupements aberrants écartés (au moins 95 %)');
  ok(Bs.length&&rms(Bs,'e300')<.7*rms(Bs,'c300'),'apprentissage : prévision à 300 m '+f2(rms(Bs,'e300')/clic(300))+' clic contre '+f2(rms(Bs,'c300')/clic(300))+' avec le catalogue seul');
  ok(D.length&&cov(D,1)>=.55&&cov(D,2)>=.85,'apprentissage, cas réaliste : '+Math.round(cov(D,1)*100)+' % à 1 incertitude (au moins 55), '+Math.round(cov(D,2)*100)+' % à 2 (au moins 85)')}
 // 10) v130 : déclinaison WMM2025 contre les valeurs de test officielles NOAA et les déclinaisons DIRCAM
 if(REF.declinaison&&typeof wmmChamp==='function'){const Dc=REF.declinaison;let e={X:0,Y:0,Z:0,D:0};for(const t of Dc.noaa){const r=wmmChamp(t.lat,t.lon,t.h,t.t);for(const k of ['X','Y','Z','D'])e[k]=Math.max(e[k],Math.abs(r[k]-t[k]))}
  ok(e.X<=Dc.tol_nT&&e.Y<=Dc.tol_nT&&e.Z<=Dc.tol_nT&&e.D<=Dc.tol_deg,'déclinaison : '+Dc.noaa.length+' valeurs de test officielles du WMM2025 retrouvées (écarts '+f2(Math.max(e.X,e.Y,e.Z))+' nT, '+e.D.toFixed(3)+'°)');
  const pb=Dc.dircam.filter(b=>!(Math.abs(declinaison(b.lat,b.lon,Dc.annee_dircam)-b.D)<=Dc.tol_dircam_deg)).map(b=>b.base+' '+declinaison(b.lat,b.lon,Dc.annee_dircam).toFixed(2)+'° (DIRCAM '+b.D+'°)');
  ok(!pb.length,'déclinaison : '+Dc.dircam.length+' bases françaises conformes à la DIRCAM'+(pb.length?' — ÉCARTS : '+pb.join(' ; '):''))}
 else if(REF.declinaison)ok(false,'déclinaison : fonction absente de l\'appli');
 // 12) v133 : trajectoires contre py_ballisticcalc (bibliothèque libre d'autres auteurs, contrôle extérieur autorisé par Flo)
 if(REF.pybc){const X=REF.pybc;for(const c of X.cas){const cc={T:15,P:1013.25,RH:0},w={sh:c.sh,zero:c.zero,zc:cc},a={mod:c.mod,bc:c.bc,v0:c.v0};let pire=0,dp='';
  for(const d in c.ext){const e=(pathRel(w,a,cc,+d,a.v0,a.v0).cm-c.ext[d])/(.25*moaCm(+d));if(Math.abs(e)>Math.abs(pire)){pire=e;dp=d}}
  ok(Math.abs(pire)<=X.tol_clic,'py_ballisticcalc '+c.nom+' : écart maximal '+(pire>=0?'+':'')+pire.toFixed(2)+' clic à '+dp+' m (tolérance '+X.tol_clic+')')}}
 // 11) v130 : arrondi au clic le plus proche, symétrique
 if(REF.arrondi){const pb=REF.arrondi.cas.filter(([x,y])=>typeof arrClic!=='function'||arrClic(x)!==y).map(([x,y])=>x+' → '+(typeof arrClic==='function'?arrClic(x):'?')+' (attendu '+y+')');
  ok(!pb.length,'clics arrondis au plus proche, demis vers l\'extérieur des deux côtés ('+REF.arrondi.cas.length+' cas)'+(pb.length?' — ÉCARTS : '+pb.join(' ; '):''))}
 return R}
// apprend une série simulée (groupements fournis, sans jamais recalculer la vérité avec l'appli)
function apprendreSerie(run,S){const w={id:'wq',name:'Q',sh:S.sh,zero:S.zero,unit:'MOA',click:.25,bl:S.bl,zc:{T:15,P:1013,RH:50,cross:0,date:'2026-01-01',aid:'aq'}};
 const a={id:'aq',wid:'wq',name:'Q',wt:S.wt,mod:S.mod,bc:S.bc,v0:S.vcat,canon:S.bl,groups:[]},d0={w:[w],a:[a],l:[{id:'lq',name:'Q',expo:'moyenne'}],opt:{}};
 const ancien=typeof db!=='undefined'?db:null;db=d0;try{lidCourant(w);zidCourant(w);
  run.g.forEach((g,i)=>a.groups.push({id:'q'+i,date:new Date(Date.parse('2026-10-01T10:00:00Z')+g[5]*7*864e5+i*6e4).toISOString(),wid:'wq',lid:w.lid,sid:'',aid:'aq',zid:w.zid,loc:'lq',
   d:g[0],n:5,dy:g[1],dx:g[2],size:g[3],clV:g[4],clH:0,T:15,P:1013,RH:50,src:'man',manV:0,manH:0,_b:!!g[6]}));
  fitAll(d0,Date.parse('2026-12-01T00:00:00Z'));const L=a.learn||{},c={T:15,P:1013,RH:50,src:'man',manV:0,manH:0,loc:d0.l[0]},vt=S.vt[run.scen];
  return{V:L.V,sV:L.sV,VT:vt,e300:predict(w,a,c,300).cm-S.vrai300[run.scen],c300:S.cat300-S.vrai300[run.scen],bl:a.groups.filter(g=>g._b).length,blRej:a.groups.filter(g=>g._b&&g.flag==='aberrant').length}}
 finally{db=ancien}}
if(typeof module!=='undefined')module.exports={verifierAudit};
