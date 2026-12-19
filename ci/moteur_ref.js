// v127 : test permanent du moteur contre des références INDÉPENDANTES de l'appli (ci/references.json).
// Jamais l'appli contre elle-même : tables standard recoupées sur deux sources, trajectoires Runge-Kutta 4 calculées hors de l'appli,
// vecteurs publiés par py_ballisticcalc. Utilisé par ci/fumee.py (dans la page) et par les tests locaux (Node).
function verifierMoteur(REF){
 const R=[],ok=(c,m)=>R.push([!!c,m]),IN=.0254,FPS=.3048,YD=.9144,moa=d=>d*.0290888;
 // 1) tables : identiques à la référence, point par point, et recoupées avec la seconde source
 for(const k of ['G1','G7','RA4']){
  const app=k=='G1'?G1:k=='G7'?G7:(typeof RA4!=='undefined'?RA4:[]),ref=REF.tables[k],n=REF.recoupement.lignes[k];
  const same=app.length===ref.length&&app.every((p,i)=>Math.abs(p[0]-ref[i][0])<1e-9&&Math.abs(p[1]-ref[i][1])<1e-9);
  const rc=REF.recoupement[k],m=new Map(app.map(p=>[+p[0].toFixed(4),p[1]])),diff=Object.keys(rc).filter(x=>m.get(+(+x).toFixed(4))!==rc[x]);
  ok(same&&app.length===n&&!diff.length,'table '+k+' : '+app.length+' points identiques à la table standard'+(diff.length?' — ÉCART avec la seconde source à Mach '+diff.join(', '):', recoupée sur '+Object.keys(rc).length+' points'))}
 // 2) atmosphère standard
 const rho=rhoAir(15,1013.25,0),son=sosAir(15);
 ok(Math.abs(rho-REF.atmosphere.rho)<5e-4&&Math.abs(son-REF.atmosphere.son)<.05,'atmosphère OACI : densité '+rho.toFixed(4)+' kg/m³, vitesse du son '+son.toFixed(2)+' m/s');
 // 3) trajectoires de référence Runge-Kutta 4 (même formule de traînée, intégration fine) : écart ≤ 0,25 clic de 1/4 MOA
 for(const c of REF.rk4.cas){if(c.mod=='RA4'&&typeof RA4==='undefined'){ok(false,'trajectoire '+c.nom+' : modèle RA4 absent');continue}const w={sh:c.sh,zero:c.zero},a={mod:c.mod,bc:c.bc},D=Object.keys(c.d).map(Number),el=zeroV(w,a,c.c,c.v0),P=trajV(w,a,c.c,el,Math.max(...D),c.v0),yz=P[c.zero].y;
  let pire=0,dp=0;for(const d of D){const e=Math.abs(((P[d].y-yz*d/c.zero)*100-c.d[d])/(.25*moa(d)));if(e>pire){pire=e;dp=d}}
  ok(pire<=.25,'trajectoire '+c.nom+' : écart maximal '+pire.toFixed(2)+' clic (à '+dp+' m) avec la référence Runge-Kutta 4')}
 // 4) vecteurs publiés (py_ballisticcalc), hauteur et temps de vol
 const at=(p,x)=>{const i=Math.floor(x),f=x-i;return{y:p[i].y+(p[i+1].y-p[i].y)*f,t:p[i].t+(p[i+1].t-p[i].t)*f}},icao={T:15,P:1013.25,RH:0};
 for(const v of REF.vecteurs.traj){const el=v.el_rad!=null?v.el_rad:v.el_moa*Math.PI/10800,P=trajV({sh:v.sh_in*IN*100,zero:100},{mod:v.mod,bc:v.bc},Object.assign({},icao,{head:v.head||0}),el,920,v.v0_fps*FPS);
  for(const [yd,path,t,tol] of v.rows){const r=at(P,yd*YD),e=r.y/IN-path;ok(Math.abs(e)<=tol&&Math.abs(r.t-t)<=.06,v.nom+' à '+yd+' yd : hauteur '+(r.y/IN).toFixed(1)+' in (publié '+path+', tolérance '+tol+'), temps '+r.t.toFixed(3)+' s (publié '+t+')')}}
 for(const z of REF.vecteurs.zero){const A=d=>zeroV({sh:z.sh_in*IN*100,zero:d},{mod:z.mod,bc:z.bc},icao,z.v0_fps*FPS),a=A(91)+(A(92)-A(91))*.44;
  ok(Math.abs(a-z.ref_rad)<=1e-4,z.nom+' : angle du zéro à 100 yd '+a.toFixed(7)+' rad (publié '+z.ref_rad+')')}
 // 5) constante de traînée : (π/8) / (1 lb/in² en kg/m²) = 5,5855e-4
 const K=Math.PI/8/(0.45359237/0.0254/0.0254);ok(Math.abs(K-5.586e-4)/K<2e-4,'constante de traînée 5,586e-4 (calculée : '+K.toExponential(4)+')');
 return R}
if(typeof module!=='undefined')module.exports={verifierMoteur};
