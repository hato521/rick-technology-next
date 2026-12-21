#version 150
in vec3 local,eye,eyeNormal;
in vec4 pigment;
in float along,life,nearness;
uniform int Part;
uniform int Cylinder;
uniform float Gold,Strength,Time,FoldCycle,Light;
uniform sampler2D Sampler0;
out vec4 fragColor;

vec3 palette(vec3 green,vec3 amber) {return mix(green,amber,Gold);}
float lattice(vec3 p) {
    p=fract(p*.1031);
    p+=dot(p,p.yzx+33.33);
    return fract((p.x+p.y)*p.z);
}
float noise3(vec3 p) {
    vec3 c=floor(p), f=fract(p);
    f=f*f*(3.-2.*f);
    vec2 d=vec2(0,1);
    return mix(mix(mix(lattice(c),lattice(c+d.yxx),f.x),mix(lattice(c+d.xyx),lattice(c+d.yyx),f.x),f.y),
               mix(mix(lattice(c+d.xxy),lattice(c+d.yxy),f.x),mix(lattice(c+d.xyy),lattice(c+d.yyy),f.x),f.y),f.z);
}
float foldAt(float index,vec2 uv) {
    // Keep bilinear taps inside one atlas tile at the equirectangular seam and poles.
    vec2 cell=vec2(mod(index,8.),floor(index/8.));
    vec2 texel=vec2(1./192.,1./96.);
    return texture(Sampler0,(cell+mix(.5*texel,1.-.5*texel,uv))/vec2(8.,6.)).r;
}
vec3 emissive(vec3 s) {
    // Retain material colour at zero. Scale emitted light in linear space, then encode for the framebuffer.
    return sqrt(s*s*Strength + (1.-Strength)*vec3(.0017,.0020,.0012));
}
void main() {
    vec3 n=normalize(eyeNormal), v=normalize(-eye);
    float facing=dot(n,v), rim=pow(1.-clamp(abs(facing),0.,1.),2.);
    vec3 deep=palette(vec3(.035,.60,.27),vec3(.74,.38,.035));
    vec3 mid=palette(vec3(.33,.90,.19),vec3(.96,.70,.09));
    vec3 hot=palette(vec3(.82,.995,.41),vec3(.995,.92,.39));
    if(Part==0) {
        vec3 metal=mix(pigment.rgb,pigment.rgb*vec3(1.28,1.02,.68),Gold);
        float light=.69+.34*max(0.,dot(n,normalize(vec3(-.42,.74,.52))));
        fragColor=vec4(clamp(metal*light*Light,0.,.85),1.);
    } else if(Part==1) {
        vec3 q=normalize(local);
        float wave=6.28318*FoldCycle;
        vec2 uv=vec2(fract(.5+atan(q.x,q.z)/6.28318+.012*sin(3.*q.y+wave)+.012*sin(3.*q.z+1.5*Time)),
                     clamp(.5-asin(clamp(q.y,-1.,1.))/3.14159+.012*sin(3.*q.x-wave)+.013*cos(4.*q.x+2.5*Time),0.,1.));
        float frame=48.*FoldCycle, first=floor(frame);
        float folds=mix(foldAt(first,uv),foldAt(mod(first+1.,48.),uv),fract(frame));
        float volume=smoothstep(.02,.95,abs(facing));
        float cloud=noise3(q*2.5+vec3(.23*sin(wave),.24*cos(wave),1.1));
        vec3 heart=palette(vec3(.75,.975,.36),vec3(.995,.89,.32));
        vec3 cool=palette(vec3(.19,.79,.37),vec3(.92,.53,.095));
        vec3 color=mix(mid,heart,.32+.54*volume+.14*cloud);
        color=mix(color,cool,clamp(folds*(.85+.13*cloud),0.,1.));
        color*=.94+.06*clamp(.5+.5*dot(n,normalize(vec3(-.4,.6,.7))),0.,1.);
        fragColor=vec4(emissive(color),1.);
    } else if(Part==2) {
        float spine=smoothstep(.12,.95,abs(facing));
        float current=.5+.5*sin(12.*along-7.*Time+2.*local.y);
        vec3 wire=mix(deep,mid,.64+.32*nearness);
        wire=mix(wire,hot,(.16+.56*spine+.17*current)*(.54+.46*nearness));
        fragColor=vec4(emissive(wire),1.);
    } else if(Part==5 || Part==6) {
        if(facing<=0.)discard;
        float alpha=(Part==5?.25*life:.55)*smoothstep(0.,.96,facing)*facing;
        // Grazing emission around the real curved nucleus. Vein roots pass through this broken rim.
        float edge=sqrt(max(0.,1.-facing*facing));
        float ring=.748+.029*sin(dot(local,vec3(6,5,3))+6.28318*FoldCycle);
        float trace=Part==6?(1.-smoothstep(.009,.047,abs(edge-ring)))*(.51+.37*sin(5.*local.y+2.*Time)):0.;
        fragColor=vec4(emissive(mix(mid,hot,trace)),(alpha+.42*trace)*Strength);
    } else {
        bool back=Part==3;
        if((back && facing>=0.) || (!back && facing<=0.))discard;
        float strip=pow(max(0.,dot(n,normalize(vec3(-.59,.24,.77)))),55.);
        strip*=.62+.38*sin(2.8*local.y);
        float lip=smoothstep(.53,.96,rim);
        float alpha=back?.042+.16*lip:.066+.33*rim+.27*strip+.21*lip;
        vec3 tint=palette(vec3(.28,.70,.43),vec3(.76,.58,.22));
        vec3 reflection=mix(tint,vec3(.84,.93,.87),.67*lip+.28*strip);
        if(Cylinder!=0) {
            // Suspended fluid against the cylindrical wall. Object coordinates keep both sides
            // continuous around the seam and the clock follows the live six-step energy account.
            float w=6.28318*FoldCycle;
            vec3 q=vec3(local.x*2.4,local.y*2.1,local.z*2.4);
            float swirl=noise3(q+vec3(.55*sin(w+local.y),.52*cos(w+local.x*2.),.5*cos(w)));
            float line=1.-smoothstep(.013,.085,abs(swirl-.51));
            vec3 fluid=emissive(mix(mix(deep,mid,swirl),hot,line*.82));
            reflection=mix(fluid,reflection,clamp(.09+.6*lip+.4*strip,0.,1.));
            alpha=clamp(alpha+(back?.44:.26)+.24*swirl+.20*line,0.,.96);
        }
        fragColor=vec4(reflection,alpha);
    }
}
