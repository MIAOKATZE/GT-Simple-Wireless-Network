#version 330 core
// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.
layout(location=0) in vec4 axisX;
layout(location=1) in vec4 axisY;
layout(location=2) in vec4 axisZ;
uniform mat4 projection, modelView;
uniform vec3 center;
flat out vec3 eye;
uniform float seconds, sizeFactor, still;
uniform int passIndex;
out vec3 local, world, normal;
out vec3 faceNormal;
flat out float pulse;
flat out vec3 address;
flat out vec3 viewLocal;
const vec2 quad[6]=vec2[6](vec2(0,0),vec2(1,0),vec2(1,1),vec2(0,0),vec2(1,1),vec2(0,1));

// A true bevel across each edge and corner. The center of each face stays flat.
void facet(out vec3 p, out vec3 n){
  int face=gl_VertexID/54, patchId=(gl_VertexID/6)%9;
  ivec2 j=ivec2(patchId%3,patchId/3)+ivec2(quad[gl_VertexID%6]);
  const float a[4]=float[4](-1.,-.86,.86,1.);
  vec3 raw=vec3(a[j.x],a[j.y],1.);
  if((face&1)!=0) raw.xz=-raw.xz;
  if(face/2==1) raw=raw.zxy;
  if(face/2==2) raw=raw.yzx;
  vec3 inner=clamp(raw,-.86,.86);
  n=normalize(raw-inner);
  p=inner+.14*n;
}

void main(){
  mat4 vp=projection*modelView;
  mat4 camera=inverse(modelView);
  vec3 right=normalize(camera[0].xyz), up=normalize(camera[1].xyz);
  eye=camera[3].xyz;
  vec2 q=quad[gl_VertexID%6];
  address=vec3(axisX.w,axisY.w,axisZ.w);
  viewLocal=vec3(0.);
  faceNormal=vec3(0.);
  if(passIndex==2){
    // Sparse point glints, with no connected edges or auxiliary surfaces.
    float id=float(gl_InstanceID);
    float azimuth=id*2.39996323+seconds*(.016+.008*cos(6.*id));
    float y=1.-2.*(id+.5)/160.;
    float r=sqrt(1.-y*y);
    vec3 dir=vec3(cos(azimuth)*r,y,sin(azimuth)*r);
    local=vec3(q*2.-1.,0.);
    pulse=pow(.5+.5*cos(seconds*(.49+.21*y)+id*7.),4.);
    float extent=.013+.033*pulse;
    world=center+sizeFactor*(dir*(1.01+.87*fract(.75488*id))+
        extent*(right*local.x+up*local.y));
    normal=dir;
    gl_Position=vp*vec4(world,1.);
    return;
  }

  vec3 origin=address;
  float phase=dot(origin,vec3(1.8,1.43,1.72))+.47*origin.x*origin.y;
  float crest=pow(.5+.5*cos(phase-2.17*seconds),4.);
  float linger=pow(.5+.5*cos(phase*.84-.34*seconds),5.);
  pulse=mix(crest,linger,still);
  float breathing=mix(.88+.12*pulse,.994+.006*pulse,still);
  float halfSide=length(axisX.xyz);
  mat3 axes=mat3(axisX.xyz,axisY.xyz,axisZ.xyz);
  vec3 pos=center+sizeFactor*origin;
  if(passIndex==1){
    local=vec3(q*2.-1.,0.);
    normal=vec3(0.,0.,1.);
    world=pos+sizeFactor*halfSide*(right*local.x+up*local.y)*2.72;
  } else {
    facet(local,normal);
    faceNormal=(axes*normal)/halfSide;
    world=pos+sizeFactor*breathing*(axes*local);
    viewLocal=transpose(axes)*(eye-pos)/(sizeFactor*breathing*halfSide*halfSide);
  }
  gl_Position=vp*vec4(world,1.);
}
