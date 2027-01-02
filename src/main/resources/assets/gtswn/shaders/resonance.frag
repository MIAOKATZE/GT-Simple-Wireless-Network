#version 330 core
// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.
uniform int passIndex;
uniform vec3 center,ink;
flat in vec3 eye;
uniform float seconds,sizeFactor,still;
in vec3 local,world,normal,faceNormal;
flat in vec3 viewLocal;
flat in float pulse;
flat in vec3 address;
out vec4 color;

float ridge(vec3 p){
  vec3 a=abs(p);
  return min(max(a.x,a.y),min(max(a.y,a.z),max(a.x,a.z)));
}

// Trace the ray through the local crystal, reflecting it at the next facet.
vec3 bounce(inout vec3 ray,vec3 p){
  vec3 distanceToWall=(1.-sign(ray)*p)/max(vec3(.0001),abs(ray));
  float t=min(distanceToWall.x,min(distanceToWall.y,distanceToWall.z));
  vec3 face=step(distanceToWall,vec3(t));
  vec3 hit=p+t*ray;
  ray*=1.-2.*face;
  return hit;
}

// Fold a small field of starlight. World-space sampling keeps the light adrift
// while the reflected image on each interior face responds to the camera.
float starlight(vec3 p){
  vec3 q=p*1.74;
  float light=0.;
  for(int j=0;j<4;j++){
    q=abs(q)/max(.19,dot(q,q))-vec3(.73,.87,.82);
    light+=exp(-abs(q.y-.16*q.x)*26.)*.31;
    q=q.yzx;
  }
  return light;
}

// A buried point and its fainter second image, with a slow aperiodic shimmer.
// Both are projected along the refracted ray, so the apparent depth changes
// continuously with parallax rather than sticking to the face.
float glimmer(vec3 p,vec3 ray,vec3 point){
  vec3 delta=point-p;
  vec3 miss=delta-ray*max(0.,dot(delta,ray));
  float aa=max(.026,fwidth(length(miss)));
  float d=dot(miss,miss);
  float k=.010+.26*aa*aa;
  return 1.37*exp(-d/k)+.56*exp(-d*7.);
}

void main(){
  if(passIndex==2){
    vec2 p=abs(local.xy);
    float r=length(p);
    float glint=exp(-r*r*19.)+.62*exp(-min(p.x,p.y)*24.-3.1*r);
    color=vec4(ink,glint*(.16+.60*pulse));
    return;
  }
  if(passIndex==1){
    float d=dot(local.xy,local.xy);
    float halo=exp(-4.55*d)*(1.-smoothstep(.48,1.,d));
    color=vec4(ink,halo*mix(.14+.28*pulse,.09+.18*pulse,still));
    return;
  }
  vec3 n=normalize(faceNormal);
  vec3 incident=normalize(world-eye);
  vec3 reflected=reflect(incident,n);
  float fresnel=pow(max(0.,1.-abs(dot(n,incident))),3.);
  float light=.5+.5*dot(n,normalize(vec3(-.35,1.,.45)));
  float sky=dot(reflected,normalize(vec3(-.37,.94,.23)));
  float windowLight=pow(max(0.,.5+.5*sky),9.);
  float glint=pow(max(0.,.5+.5*dot(reflected,normalize(vec3(.81,.49,.62)))),48.);
  float wall=ridge(local);
  float cut=smoothstep(.83-.48*fwidth(wall),.93+.48*fwidth(wall),wall);
  vec3 ray=refract(normalize(local-viewLocal),normalize(normal),.64);
  vec3 entryRay=ray;
  vec3 back=bounce(ray,.998*local);
  vec3 reflectionRay=ray;
  vec3 second=bounce(ray,.998*back);
  float seam=pow(ridge(back),12.);
  float reflection=pow(ridge(second),9.);
  float depth=distance(local,back)*.5;
  // Blend the sampled light, never the clocks. Scrubbing after hours of
  // operation must move the lighting as smoothly as it does on the first frame.
  float fast=seconds*.41, time=seconds*.073;
  vec3 offsetFast=vec3(sin(fast*.81),cos(fast),sin(fast*.53));
  vec3 offsetSlow=vec3(sin(time*.81),cos(time),sin(time*.53));
  vec3 p=(world-center)/sizeFactor+.26*refract(incident,n,.64)+.13*reflected;
  p+=vec3(.12,.14,.09)*mix(offsetFast,offsetSlow,still);
  float dust=starlight(p+.09*second);
  float wave=dot(p,vec3(3.71,-2.65,3.18))+1.3*back.y-.72*second.x;
  float fire=pow(.5+.5*mix(sin(wave-1.5*fast),sin(wave-1.5*time),still),6.);
  float phase=2.*wave-.78*back.z;
  float veil=.5+.5*mix(sin(phase+1.56*fast),sin(phase+1.56*time),still);
  vec3 body=ink*ink*(.10+.21*light+.09*pulse);
  body*=mix(1.,.53,still)*(.75+.38*veil);
  body+=ink*(.31*fire+.16*pulse+.22*seam+.115*reflection+.42*dust)*(.52+.48*depth);
  vec3 rim=mix(ink,vec3(1.),.55);
  body+=rim*(.26*fresnel+.36*windowLight+.51*glint);
  body=mix(body,rim*(.42+.4*light+.24*pulse+.45*windowLight),cut);
  if(still>0.){
    float sig=dot(address,vec3(3.712,-11.38,6.1));
    float tide=.50+.24*sin(.53*seconds+sig)+.16*sin(.39*seconds-.61*sig)+.10*cos(.274*seconds+.71*sig);
    float flash=smoothstep(.33,.94,tide);
    vec3 point=.23*sin(vec3(sig*.72,sig*1.31,sig*.37)+time*.52);
    float star=glimmer(local,entryRay,point)+.35*glimmer(back,reflectionRay,point);
    vec3 panes=.5+.5*sin(4.7*back+2.61*second+vec3(.1,.2,.7)*time);
    float lightwell=smoothstep(.09,.91,panes.x*panes.y+panes.z*.52);
    vec3 glass=ink*(.024+.093*light+.11*tide)*(.55+lightwell);
    glass+=ink*(.22*seam+.113*reflection+.115*fire+.18*dust)*(.3+.7*depth);
    glass+=ink*(.19*fresnel+.21*windowLight+.4*glint+.068*veil);
    float focus=.19+.81*pow(abs(dot(n,incident)),2.);
    glass=.61*glass+rim*(star*(.05+1.13*flash)*focus+.038*pulse);
    glass=mix(glass,rim*(.37+.49*light+.22*flash+.34*windowLight),cut);
    // The local X faces follow the normal of the half-twist. A wider silver
    // reflection on them reveals which side of each crystal faces the viewer.
    float shine=.63*abs(normalize(normal).x)+.37*abs(normalize(viewLocal).x);
    float proximity=smoothstep(-1.5,1.5,dot(address,-incident));
    glass*=.72+.42*shine+.13*proximity;
    glass+=ink*shine*(.15+.16*lightwell+.1*fire)*(1.-cut);
    body=mix(body,glass,still);
  }
  color=vec4(body,1.);
}
