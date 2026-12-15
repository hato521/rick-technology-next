#extension GL_ARB_explicit_attrib_location : require
uniform sampler2D Sampler0;
uniform float RimPhase;
uniform vec3 SpinTurns;     // inner carrier, outer paint, rotating silhouette
uniform vec4 WaveAngles;    // drift, broad highlight position/width, inner-to-rim join (radians)
uniform int Detail;
uniform int Style;
uniform vec4 StrokePhase;   // inner/rim brush age, seconds in noise block, slow highlight drift
uniform ivec3 StrokeCycle;  // inner/rim brush indices, noise block index
in vec2 uv;
layout(location=0) out vec4 fragColor;
layout(location=1) out vec4 glowColor;

// A native face is already unlit. A pack also receives the same brush masks as an
// additive eyes material so its lighting and bloom can treat the highlights separately.
void finishPaint(vec3 pigment, float alpha, float emission) {
    vec3 lit = clamp(pigment, 0.0, 1.0);
    vec3 tint = lit / max(max(lit.r, max(lit.g, lit.b)), .20);
    fragColor = vec4(lit + emission * tint * (1.0 - lit), alpha);
    glowColor = vec4(lit * emission * .72, alpha);
}

const float TAU = 6.28318530718;

vec3 gradient(uvec3 index) {
    uint key = index.x*0x9e3779b9u ^ index.y*0x85ebca6bu ^ index.z*0xc2b2ae35u;
    key = (key^(key>>16u))*0x7feb352du;
    key = (key^(key>>15u))*0x846ca68bu;
    key ^= key>>16u;
    int axis = int(key%3u);
    float a = (key&8u)==0u ? -1.0 : 1.0;
    float b = (key&16u)==0u ? -1.0 : 1.0;
    if (axis==0) return vec3(0,a,b);
    if (axis==1) return vec3(b,0,a);
    return vec3(a,b,0);
}

float contribution(uvec3 cell, vec3 offset) {
    float weight = max(.60-dot(offset,offset),0.0);
    weight *= weight;
    return weight*weight*dot(gradient(cell),offset);
}

float snoise3D(vec3 p, uint zSteps) {
    // Simplex gradient noise uses the four corners of a skewed tetrahedron.
    vec3 cell = floor(p+dot(p,vec3(1.0/3.0)));
    vec3 d0 = p-cell+dot(cell,vec3(1.0/6.0));
    float xy = step(d0.y,d0.x);
    float xz = step(d0.z,d0.x);
    float yz = step(d0.z,d0.y);
    vec3 rank = vec3(xy+xz,1.0-xy+yz,2.0-xz-yz);
    vec3 one = step(vec3(1.5),rank);
    vec3 two = step(vec3(.5),rank);
    // Translating z by 3*k moves the skewed lattice by (k,k,4*k).
    // Hash the global cell, but compute distances from the small local coordinates.
    uvec3 origin = uvec3(ivec3(cell)) + uvec3(zSteps,zSteps,4u*zSteps);
    float value = contribution(origin,d0)
                + contribution(origin+uvec3(one),d0-one+1.0/6.0)
                + contribution(origin+uvec3(two),d0-two+1.0/3.0)
                + contribution(origin+uvec3(1),d0-.5);
    return clamp(32.0*value,-1.0,1.0);
}

float animatedNoise(vec2 xy, float offset, uint stepsPerBlock) {
    // In one 600-second block, the old z rates advance by exactly 3 * stepsPerBlock.
    float localZ = offset + StrokePhase.z * (float(stepsPerBlock) / 200.0);
    return snoise3D(vec3(xy,localZ),uint(StrokeCycle.z)*stepsPerBlock);
}

vec2 circleAt(float angle) {
    return vec2(cos(angle),sin(angle));
}

// Last fully opaque paint along each rotating ray, inset for bilinear filtering.
const float paintEdge[128] = float[128](
    0.86314, 0.86314, 0.86341, 0.86553, 0.86975, 0.87673, 0.91745, 0.91833,
    0.91376, 0.91048, 0.89729, 0.89492, 0.89299, 0.89299, 0.89299, 0.89307,
    0.89307, 0.89781, 0.89781, 0.89781, 0.89916, 0.90143, 0.90645, 0.91103,
    0.92775, 0.93264, 0.93970, 0.94101, 0.94098, 0.93957, 0.93957, 0.93370,
    0.92815, 0.92017, 0.91522, 0.90728, 0.90683, 0.90683, 0.90683, 0.90752,
    0.91436, 0.92358, 0.92864, 0.93475, 0.93613, 0.93862, 0.93629, 0.93036,
    0.93036, 0.92852, 0.92726, 0.92726, 0.92726, 0.92474, 0.92433, 0.92067,
    0.91922, 0.91922, 0.90897, 0.90049, 0.89502, 0.89502, 0.89475, 0.88658,
    0.88034, 0.87497, 0.87413, 0.87347, 0.87347, 0.87347, 0.87763, 0.91475,
    0.90328, 0.89739, 0.88651, 0.87327, 0.86784, 0.86659, 0.86435, 0.86407,
    0.86407, 0.85876, 0.85691, 0.85595, 0.85595, 0.85595, 0.85835, 0.85867,
    0.86135, 0.87628, 0.87939, 0.88413, 0.87849, 0.87849, 0.87849, 0.87122,
    0.86525, 0.85331, 0.84205, 0.83526, 0.83526, 0.83526, 0.83694, 0.83990,
    0.85251, 0.85883, 0.86042, 0.86488, 0.86637, 0.86659, 0.86435, 0.86407,
    0.86407, 0.86407, 0.86435, 0.86659, 0.86684, 0.86684, 0.86913, 0.86930,
    0.87184, 0.86353, 0.86153, 0.86135, 0.86135, 0.86135, 0.86300, 0.86314);

// The bank contains unordered silhouettes traced from the reference and the
// local optical velocity of their edges in radii/second. All contour distances
// are in portal radii, so one smoothstep covers a boundary at every view angle.
const float INTERVAL = 11.8;
const float DISTANCE_RANGE = .34;

int shapeFor(uint epoch) {
    uint k = epoch + 823u;
    k = (k^(k>>16u))*0x7feb352du;
    k = (k^(k>>15u))*0x846ca68bu;
    k ^= k>>16u;
    // Adjacent events draw from disjoint banks, including across clock cycles.
    return int(2u*(k&3u)+(epoch&1u));
}

vec4 brushSample(int shape,vec2 q) {
    vec2 tile = vec2(float(2+shape%2),float(shape/2));
    vec2 local = clamp(.5+.5*q,vec2(.5/512.0),vec2(1.0-.5/512.0));
    return textureLod(Sampler0,.25*(tile+local),0.0);
}

vec4 baseSample(vec2 uv) {
    return textureLod(Sampler0,uv*vec2(.5,1.0),0.0);
}

vec2 advectedBrush(int shape,vec2 q,float age) {
    // Each key advances independently while visible. Key age resets only
    // after its weight reaches zero, so shear cannot accumulate with uptime.
    float radius=length(q);
    float lead=radians(mix(-1.0,11.8,1.0-smoothstep(.24,.58,radius)))*age;
    q=mat2(cos(lead),-sin(lead),sin(lead),cos(lead))*q;
    // Inverse of dr/dt = -k*r*(1-r): a brush travels inward while neither
    // the center nor the rim is a discontinuous injection boundary.
    float stretch=exp(.108*age);
    q*=stretch/(1.0+radius*(stretch-1.0));
    vec2 tile = vec2(float(shape%4),float(2+shape/4));
    vec2 uv = clamp(.5+.5*q,vec2(.5/256.0),vec2(1.0-.5/256.0));
    vec2 velocity = .55*(2.0*baseSample(vec2(.25,.125)*(tile+uv)).ba-1.0);
    // The common rotation is already in q. Only the local residual is advected,
    // over one bounded brush interval so the center never winds into threads.
    // Sub-pose interpolation spans 0.4 seconds of source paint over one long
    // lifetime. Its original velocities only deform the two neighboring poses.
    float pose=.2*clamp(age/4.6,-1.0,1.0);
    vec2 residual = velocity-radians(7.5)*vec2(-q.y,q.x);
    vec2 first = brushSample(shape,q-(pose+.2)*residual).rg;
    vec2 last = brushSample(shape,q-(pose-.2)*residual).ba;
    first = (DISTANCE_RANGE/5.0)*sinh(2.31243834*(2.0*first-1.0));
    last = (DISTANCE_RANGE/5.0)*sinh(2.31243834*(2.0*last-1.0));
    return mix(first,last,smoothstep(-.2,.2,pose));
}

float inkCoverage(float distance) {
    float aa = clamp(.55*fwidth(distance),.0018,.020);
    return smoothstep(-aa,aa,distance);
}

float cutCoverage(float distance) {
    // Filter the final contour in screen pixels, with no fixed near-view blur.
    float aa=clamp(.47*fwidth(distance),.00040,.020);
    return smoothstep(-aa,aa,distance);
}

uniform vec3 BaseColor;
uniform vec3 SurfaceColor;
uniform vec3 HighlightColor;
// Only the final pigment application depends on the gun color. All masks and
// paint joins continue to measure the same original green reference swatches.
vec3 defaultPigment(vec3 paint) {
    if (Style == 0) return vec3(.025+.75*paint.r,.09+.84*paint.g,.19+.86*paint.g);
    if (Style == 2) return vec3(.25+.85*paint.g,.125+.86*paint.g,.046+.84*paint.b);
    return paint;
}

vec3 pigmentTint(vec3 original, vec3 selected, float referenceValue) {
    return selected.r < 0.0 ? defaultPigment(original) : selected * (max(original.r,max(original.g,original.b))/referenceValue);
}
vec3 surfacePaint(vec2 p,vec2 paint,vec3 source, out float referenceGreen, out float emission) {
    vec2 q = p/.91;
    float radius = length(q);
    float spin = TAU*SpinTurns.x;
    float c = cos(spin), s = sin(spin);
    q = mat2(c,-s,s,c)*q;

    // A continuous time offset lets neighboring gaps open at different instants.
    // Each new shape takes over at full opacity; no painted RGB frames are faded.
    float drift = Detail >= 3 ? animatedNoise(1.5*q,2.6,13u) : sin(2.7*q.x+WaveAngles.x+2.6);
    // Offset the renewal by position in the rotating painting, including along
    // a single arm. Its tip and belly can change at different times.
    float clock = StrokePhase.x+(9.43+2.10*drift+1.6*q.y)/INTERVAL;
    uint epoch = uint(StrokeCycle.x)+uint(floor(clock));
    float age = fract(clock);
    // Let each measured contour travel before the next one takes over. A
    // full-interval average trims pointed tongues and fills narrow negative cuts.
    float w = smoothstep(.29,.71,age);
    // Off the transition only one key contributes. Keep screen derivatives
    // downstream, after the branches join, for consistent contour filtering.
    vec2 d;
    if (w == 0.0) d = advectedBrush(shapeFor(epoch),q,age*INTERVAL);
    else if (w == 1.0) d = advectedBrush(shapeFor(epoch+1u),q,(age-1.0)*INTERVAL);
    else {
        vec2 a = advectedBrush(shapeFor(epoch),q,age*INTERVAL);
        vec2 b = advectedBrush(shapeFor(epoch+1u),q,(age-1.0)*INTERVAL);
        vec2 bias = mix(vec2(.29,.27),vec2(.80,.42),smoothstep(.24,.44,radius));
        d = mix(a,b,w) + bias*w*(1.0-w)*abs(a-b);
    }
    d += vec2(.009,.005)*drift;
    d -= .004*(1.0-smoothstep(.14,.38,radius));

    // Blend contour distances into the original outer paint before coloring.
    // The undercoat carries bare green even when a broad gap opens in the ink.
    vec2 coatUV = vec2(.5,0.0) + .25 + .25*paint;
    vec4 coat = baseSample(coatUV*vec2(1.0,.5));
    float staticD = (2.0*coat.a-1.0)*DISTANCE_RANGE;
#ifdef RT_INNER
    // Noise is bounded by one. Below .657 the blend is zero even at its peak.
    // Keep the derivatives of the resulting distances outside this branch.
    float join = 0.0;
    if (radius > .656) {
        float edge = radius + .033*snoise3D(vec3(2.0*q,1.73),0u);
        join = smoothstep(.69,.865,edge);
    }
#else
    float edge = radius + .033*snoise3D(vec3(2.0*q,1.73),0u);
    float join = smoothstep(.69,.865,edge);
#endif
    float body = mix(d.x,staticD,join) + .42*join*(1.0-join)*abs(d.x-staticD);
    vec3 lime = mix(vec3(.384,.784,.137),vec3(.414,.801,.158),smoothstep(.1,.7,radius));
    vec3 ink = mix(lime,vec3(.452,.846,.352),cutCoverage(d.y+.003));
    ink = mix(ink,source,join*smoothstep(-.003,.012,staticD));
    float coverage = cutCoverage(body);
    referenceGreen = mix(coat.g,ink.g,coverage);
    emission = .13 * coverage * smoothstep(.802,.844,ink.g);
    return mix(pigmentTint(coat.rgb,BaseColor,.55),pigmentTint(ink,SurfaceColor,.80),coverage);
}

// Outer strokes are measured along and inward from the *current* rim. The
// periodic angular gutter prevents a cut at 3 o'clock. The row clamp prevents
// an expanding edge from sampling the next shape, or the original black sky.
float stripRow(int key,float ratio) {
    float y = clamp((ratio-.59)/.425, .5/128.0, 1.0-.5/128.0);
    return .5+(float(key)+y)/16.0;
}

vec4 outerKey(int key, vec2 local, float age) {
    float angle = fract(local.x);
    vec2 velUV = vec2((769.0+254.0*angle)/1024.0,stripRow(key,local.y));
    vec2 measured = (2.0*baseSample(velUV).rg-1.0)*vec2(.14,.23);
    // Keep the common orbital component in local.x and integrate only the
    // remaining velocity. The radial component carries strokes in from the lip.
    vec2 speed = vec2(.0018+.24*clamp(measured.x,-.006,.032),
                      -.008+.15*clamp(measured.y,-.10,.04));
    vec2 previous = local - age*speed;
    vec2 uv = vec2((1.0+766.0*fract(previous.x))/1024.0,stripRow(key,previous.y));
    vec4 field = baseSample(uv);
    return vec4(.15*(2.0*field.rgb-1.0),field.a);
}

float mainHighlight(float turns,float rho) {
    float slot = floor(2.0*fract(turns-.07));
    float phase = TAU*(fract(turns-.07)*2.0-slot-.5)*.5;
    float center = mix(.805,.800,slot)+.017*sin(WaveAngles.y+2.7*slot);
    vec2 halfSize = mix(vec2(.64,.181),vec2(.427,.126),slot);
    halfSize.x *= 1.0+.10*sin(WaveAngles.z+slot);
    vec2 pos = vec2(phase,rho-center)/halfSize;
    vec2 uv = clamp(.5+.5*pos,0.0,1.0);
    // Only alpha in these two velocity-strip tiles is used for the wide brushes.
    vec2 at = vec2((768.5+255.0*uv.x)/1024.0,(1024.5+128.0*slot+127.0*uv.y)/2048.0);
    return baseSample(at).a;
}

vec4 brushRandom(uint key) {
    uvec4 k = key+uvec4(7u,347u,941u,3863u);
    k = (k^(k>>16u))*0x7feb352du;
    k = (k^(k>>15u))*0x846ca68bu;
    return vec4(k^(k>>16u))*(1.0/4294967296.0);
}

float smallHighlight(float turns,float rho,int count,float row,bool chip) {
    float field=fract(turns+.173*row)*float(count);
    uint cell=uint(floor(field))+uint(row)*211u;
    vec4 timing=brushRandom(cell);
    // Fit whole lifetimes in each block so a glint already on screen survives the boundary.
    uint perBlock=uint(round(600.0/(2.8+2.4*timing.x)));
    float clock=(StrokePhase.z/600.0)*float(perBlock)+timing.y;
    float age=fract(clock);
    uint cycle=uint(StrokeCycle.z)*perBlock+uint(floor(clock));
    vec4 seed=brushRandom(cell+541u*cycle);
    float life=smoothstep(0.0,.14,age)*(1.0-smoothstep(.84,1.0,age));
    float dx=(fract(field)-(.36+.28*seed.x)-.055*(age-.5))*TAU/float(count);
    float length=chip ? mix(.013,.036,seed.y) : (.20+.13*seed.y)*TAU/float(count);
    float u=clamp(dx/length,-1.0,1.0);
    float center=chip ? .725+.235*seed.z : .715+.051*mod(row,3.0)+.119*seed.z;
    center+=.024*(.5-age)-(.11+.19*seed.w)*dx;
    if (!chip) center+=.011*(u*u-.45)*(2.0*seed.z-1.0);
    float width=chip ? mix(.0075,.015,seed.w) : mix(.007,.016,seed.w);
    float taper = chip ? sqrt(max(1.0-u*u,0.0)) : (1.0-u*u)*(1.0+.24*u);
    float dist=min(length-abs(dx),width*taper*(.55+.45*life)-abs(rho-center));
    return life*inkCoverage(dist);
}

vec3 rimPaint(float theta,float rho,vec3 source,out float referenceGreen,out float emission) {
    float turns = theta/TAU-SpinTurns.y;
    vec2 direction = circleAt(TAU*fract(turns));
    const float rimInterval=10.4;
    float clock = StrokePhase.y+(27.31+1.75*animatedNoise(1.3*direction,0.0,12u)+.85*direction.x)/rimInterval;
    uint epoch = uint(StrokeCycle.y)+uint(floor(clock));
    float age = fract(clock);
    float w = smoothstep(.30,.70,age);
    vec2 local = vec2(turns,rho);
    vec4 field;
    if (w == 0.0) field = outerKey(shapeFor(epoch),local,rimInterval*age);
    else if (w == 1.0) field = outerKey(shapeFor(epoch+1u),local,rimInterval*(age-1.0));
    else {
        vec4 a = outerKey(shapeFor(epoch),local,rimInterval*age);
        vec4 b = outerKey(shapeFor(epoch+1u),local,rimInterval*(age-1.0));
        field = mix(a,b,w);
        field.xy += vec2(.85,.82)*w*(1.0-w)*abs(a.xy-b.xy);
    }
    // Median swatches from the front reference. Bare ground, lime, mint and
    // pale tips receive separate colors; changing the ground cannot wash the ink out.
    float side = smoothstep(.70,.86,rho);
    float lip = smoothstep(.85,.97,rho);
    vec3 ground = mix(vec3(69,127,9),vec3(90,137,23),side);
    ground = mix(ground,vec3(97,152,46),lip);
    ground += 6.0*clamp((source.g-.52)*4.0,-1.0,1.0);
    vec3 body = mix(vec3(119,181,63),vec3(123,181,85),side);
    vec3 lime = mix(vec3(125,203,50),vec3(140,206,67),side);
    vec3 mint = mix(vec3(139,213,99),vec3(155,219,122),lip);
    vec3 bright = mix(lime,mint,smoothstep(.22,.82,field.a));
    vec3 pigment = mix(body,bright,inkCoverage(field.y));
    float ink = inkCoverage(field.x);
    vec3 color = mix(pigmentTint(ground/255.0,BaseColor,.55),pigmentTint(pigment/255.0,SurfaceColor,.80),ink);
    float drift=StrokePhase.w;
    float highlights=mainHighlight(turns,rho);
    highlights=max(highlights,smallHighlight(turns+21.0*drift,rho,10,0.0,false));
    highlights=max(highlights,smallHighlight(turns-16.0*drift,rho,12,1.0,false));
    highlights=max(highlights,smallHighlight(turns+12.0*drift,rho,11,2.0,false));
    if (Detail >= 3) {
        highlights=max(highlights,smallHighlight(turns-23.0*drift,rho,9,4.0,false));
        highlights=max(highlights,smallHighlight(turns+28.0*drift,rho,8,5.0,false));
        highlights=max(highlights,smallHighlight(turns-30.0*drift,rho,26,3.0,true));
    }
    vec3 pale = vec3(205,215,198)/255.0;
    referenceGreen = mix(mix(ground.g,pigment.g,ink)/255.0,pale.g,highlights);
    emission = max(.11 * ink * smoothstep(202.0,216.0,pigment.g), .86 * highlights);
    return mix(color,HighlightColor.r < 0.0 ? defaultPigment(pale) : HighlightColor,highlights);
}

// Low detail uses the original baked brush with a separate mask for each pigment.
vec3 bakedPaint(vec3 paint) {
    float ink = smoothstep(.51,.72,paint.g);
    float glint = smoothstep(.38,.46,min(paint.r,paint.b));
    vec3 original = defaultPigment(paint);
    float value = max(paint.r,max(paint.g,paint.b));
    vec3 base = BaseColor.r < 0.0 ? original : BaseColor*(value/.57);
    vec3 surface = SurfaceColor.r < 0.0 ? original : SurfaceColor*(value/.82);
    vec3 highlight = HighlightColor.r < 0.0 ? original : HighlightColor*(value/.91);
    return mix(mix(base,surface,ink),highlight,glint);
}

// 这里是传送门门面绘制的核心算法，修改此处数值会影响传送门的呈现效果。
void main() {
    vec2 p = uv * 2.0 - 1.0;
#ifndef RT_INNER
    // With the original derivative path, skip only fully transparent lanes.
    // (.91 * 1.042 + .022)^2 < .943 even at peak relief and maximum AA.
    // Keep the footprint so each covered lane still has its derivative neighbours.
    vec2 nearest = max(abs(p)-fwidth(p),vec2(0.0));
    if (dot(nearest,nearest)>.943) discard;
#endif
    float angle = TAU*SpinTurns.y;
    float s = sin(angle);
    float c = cos(angle);
    vec2 paint = mat2(c, -s, s, c) * p;

    float r = length(paint);
#ifndef RT_INNER
    float theta = atan(p.y,p.x+(p.x==0.0?.00001:0.0));
    // This program accepts three gun styles and only the non-pixel tiers.
    // Keep the uniform exit here: on 610M/Zink, removing it or testing Detail
    // alone changes the derivative-sensitive join at radius .804 * .91.
    if (Style < 0 || Style > 2 || Detail < 1 || Detail > 3) {
        discard;
        return;
    }
#endif

#ifdef RT_INNER
    vec2 footprint = fwidth(p);
    vec2 nearest = max(abs(p)-footprint,vec2(0.0));
    if (dot(nearest,nearest)>1.0) discard;
    // The animated edge is at least .86905 and AA reaches .022. Middle/high
    // use its radius again only above .682*.91. On low the first glint cannot
    // reach r=.50, and the broad highlight already samples its clamped V there.
    float inner = Detail == 1 ? .50 : .61;
    float theta = atan(p.y,p.x+(p.x==0.0?.00001:0.0));
    float rimRadius = .91;
    bool needsRim = r + length(footprint) > inner;
    if (needsRim) {
#endif
    // Follow the rotating outline. Stagger local lifetimes in this moving frame
    // so a peak can flatten without making the whole door expand or contract.
    float phase = fract(theta/TAU-SpinTurns.z);
    vec2 edgeUV = vec2((769.0+254.0*phase)/1024.0,1024.5/2048.0);
    float profile = baseSample(edgeUV).b;
    vec2 axis=circleAt(TAU*phase);
    float clock=RimPhase+2.0*phase+.38*animatedNoise(1.65*axis,0.0,26u);
    float life=smoothstep(.035,.78,.5-.5*cos(TAU*clock));
    float relief=clamp(.08*(2.0*profile-1.0),-.045,.042);
#ifdef RT_INNER
        rimRadius = .91*(1.0+life*relief);
    }
#else
    float rimRadius = .91*(1.0+life*relief);
#endif
    float mask = r-rimRadius;
    float aa = clamp(fwidth(mask),.006,.022);
    if (mask >= aa) discard;
    float coverage = 1.0-smoothstep(-aa,aa,mask);

    if (r > .24) {
        const float pinStart = .67;
        float pinnedRadius = r;
        if (r > pinStart) {
            float azimuth = atan(paint.y, paint.x + (paint.x == 0.0 ? .00001 : 0.0));
            float sector = fract(azimuth / TAU) * 128.0;
            int i = int(floor(sector)) % 128;
            float boundary = mix(paintEdge[i], paintEdge[(i+1)%128], fract(sector));
            float outer = smoothstep(pinStart, rimRadius, r);
            float sampleRadius = min(r, rimRadius) + outer * (boundary - rimRadius);
            pinnedRadius = min(sampleRadius, boundary);
        }
        // Keep the original GPU divide even where the two radii are equal.
        paint *= pinnedRadius / r;
    }
    vec4 source = baseSample((.25 + .25 * paint)*vec2(1.0,.5));

    vec3 color;
    float emission;
    if (Detail == 1) {
        // Keep one moving broad brush; omit the renewal field, rim sampling and smaller flecks.
        float turns = theta/TAU-SpinTurns.y;
#ifdef RT_INNER
        float accent = mainHighlight(turns,r/rimRadius);
        if (needsRim) accent = max(accent,
                           smallHighlight(turns+21.0*StrokePhase.w,r/rimRadius,10,0.0,false));
#else
        float accent = max(mainHighlight(turns,r/rimRadius),
                           smallHighlight(turns+21.0*StrokePhase.w,r/rimRadius,10,0.0,false));
#endif
        color = mix(bakedPaint(source.rgb), HighlightColor.r < 0.0 ? defaultPigment(vec3(.86,.9,.81)) : HighlightColor,accent);
        fragColor = vec4(min(color,vec3(1.0)),coverage);
        return;
    } else {
        float radius = r/.91;
        float innerGreen, outerGreen;
        if (radius >= .804) color = rimPaint(theta,r/rimRadius,source.rgb,outerGreen,emission);
        else {
            color = surfacePaint(p,paint,source.rgb,innerGreen,emission);
            float ground = 1.0-smoothstep(.54,.70,innerGreen);
            // Reproduce the dark-ground lift through the same pigment mapping.
            vec3 lift = vec3(-.014,.023,.009)*ground;
            vec3 baseLift = pigmentTint(source.rgb+lift,BaseColor,.55)-pigmentTint(source.rgb,BaseColor,.55);
            color = max(color + baseLift,vec3(.012,0.0,.012));
            innerGreen += .023*ground;
            if (radius > .682) {
                float rimEmission;
                vec3 outer = rimPaint(theta,r/rimRadius,source.rgb,outerGreen,rimEmission);
                float turn = theta - WaveAngles.w;
                float join = smoothstep(.707,.779,radius+.024*animatedNoise(2.8*circleAt(turn),0.0,54u));
                join += (outerGreen-innerGreen)*join*(1.0-join);
                color = mix(color,outer,join);
                emission = mix(emission,rimEmission,join);
            }
        }
    }
    finishPaint(color,coverage,emission);
}

