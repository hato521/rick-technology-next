#version 150
in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;
uniform mat4 ModelViewMat, ProjMat;
uniform int Part;
uniform int Cylinder;
uniform float Time, FoldCycle, Ages[9], Seeds[9];
out vec3 local, eye, eyeNormal;
out vec4 pigment;
out float along, life, nearness;

float pick(float seed) { return fract(sin(seed*1.7219)*15117.371); }
vec3 centre() {
    return vec3(.008*sin(37.*Time)+.005*sin(31.*Time+1.1),
         .89+.010*sin(35.*Time+1.4), .010*sin(43.*Time+.8));
}
float wall(float y) {
    if(Cylinder!=0)return .68;
    float h=max(0.,y-1.38);
    return sqrt(max(.014,.68*.68-h*h));
}
vec3 inside(vec3 p,float margin) {
    p.y=clamp(p.y,.117,Cylinder!=0?1.84:1.999);
    p.xz*=min(1.,(wall(p.y)-margin)/max(.001,length(p.xz)));
    return p;
}
const float heights[9]=float[9](1.97,.155,1.34,.23,1.88,.32,1.74,.165,1.15);
vec3 parentPath(float s,int lane,float k) {
    float hand=mod(float(lane),2.)>.5?1.:-1.;
    float angle=float(lane)*2.400+.45+(pick(k)-.5)*1.18;
    float end=heights[lane]+.11*(pick(k+11.)-.5);
    float envelope=sin(3.14159*s);
    float bend=mix(.17,.37,pick(k+18.));
    float swell=bend*sin(mix(7.,12.,pick(k+8.))*s+6.28318*FoldCycle+.25*k)+.12*sin(16.*s-3.5*Time+k*.7);
    // The last part of each fine discharge follows the inside wall at grazing incidence.
    float phi=angle+hand*(.26*s+.48*smoothstep(.55,1.,s))+envelope*swell+.10*sin(2.*Time+k)*s;
    float y=mix(centre().y,end,s)+envelope*(.084*sin(8.*s+2.5*Time+k)+.034*sin(18.*s-3.*Time+k));
    float r=mix(.13,wall(y)-.030,smoothstep(0.,.72,s));
    r+=envelope*(.050*sin(8.*s-3.5*Time+k)-.023*sin(16.*s+2.*Time+k));
    return inside(vec3(r*cos(phi),y,r*sin(phi)),.030);
}
vec3 path(float s,int lane,float k,bool fork) {
    if(!fork) return parentPath(s,lane,k);
    float start=.32+.34*pick(k+3.);
    vec3 p=parentPath(start+(.96-start)*s,lane,k);
    // Some side veins meet another vein near the wall, opening small windows like those in the close-up.
    int neighbor=lane==0?6:(lane==4?2:3);
    vec3 end=parentPath(.82,neighbor,Seeds[neighbor]);
    float connect=smoothstep(.05,1.,s);
    float phi=atan(p.z,p.x);
    float target=atan(end.z,end.x);
    float arc=atan(sin(target-phi),cos(target-phi));
    float radius=mix(length(p.xz),length(end.xz),connect);
    p.y=mix(p.y,end.y,connect)+.065*sin(3.14159*s)*sin(8.*s+2.*Time+k);
    p.xz=radius*vec2(cos(phi+connect*arc),sin(phi+connect*arc));
    return inside(p,.027);
}
void main(){
    vec3 p=Position, n=Normal;
    local=Position; pigment=Color; along=0.; life=1.;
    if(Part==1 || Part==6){
        vec3 q=normalize(Position);
        float lobes=.067*sin(4.5*q.x+2.*q.y+1.4*sin(2.*Time))*
                        sin(4.*q.y-1.6*q.z+.6*sin(5.*Time));
        float tremor=.022*sin(dot(q,vec3(4,6,3))+36.*Time)
                    +.016*sin(dot(q,vec3(-7,2,5))-43.*Time);
        float skin=1.+lobes+tremor+.053*sin(4.*q.z+2.*q.y+1.4)*cos(3.*q.x-1.5*q.y);
        p=centre()+q*vec3(.375,.35,.337)*skin*(Part==6?1.36:1.);
        n=normalize(q+vec3(.08*sin(q.y*7.+2.*Time),0,.08*cos(q.x*7.-3.*Time)));
    } else if(Part==2 || Part==5) {
        int lane=int(UV0.x+.01);
        bool fork=UV0.y>.5;
        float age=Ages[lane], k=Seeds[lane];
        float a=fork?clamp((age-.14)/.83,0.,1.):age;
        float breath=smoothstep(0.,mix(.10,.22,pick(k+7.)),a)*(1.-smoothstep(mix(.65,.82,pick(k+19.)),1.,a));
        if(fork)breath*=smoothstep(.08,.42,pick(k+24.));
        const float capStart=.957;
        float s=min(1.,Position.x/capStart)*mix(.40,1.,smoothstep(0.,.25,a));
        p=path(s,lane,k,fork);
        vec3 axis=normalize(path(min(1.,s+.013),lane,k,fork)-path(max(0.,s-.013),lane,k,fork)+vec3(0,.00001,0));
        // Pick a local frame without imposing a camera-facing ribbon on the three-dimensional curve.
        vec3 side=normalize(cross(axis,normalize(vec3(p.x,.19,p.z)))+vec3(.00002,0,0));
        n=Position.y*side+Position.z*cross(axis,side);
        // The screen reference has hairline scatter separated by open glass. No thick root or trunk.
        float width=mix(.0060,.0101,pick(k+5.))*mix(1.,.75,s)*(1.+.16*sin(9.*s-5.5*Time+k));
        width*=mix(1.,.55,float(fork))*breath;
        float cap=1.570796*smoothstep(capStart,1.,Position.x);
        p+=width*(n*cos(cap)*(Part==5?2.25:1.)+axis*sin(cap));
        local=p; along=s; life=breath;
    }
    vec4 view=ModelViewMat*vec4(p,1.);
    eye=view.xyz;
    eyeNormal=normalize(mat3(ModelViewMat)*n);
    nearness=clamp(.5+.75*dot(mat3(ModelViewMat)*(p-centre()),normalize(-eye)),0.,1.);
    gl_Position=ProjMat*view;
}
