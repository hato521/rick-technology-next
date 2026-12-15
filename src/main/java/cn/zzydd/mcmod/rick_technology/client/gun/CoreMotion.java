package cn.zzydd.mcmod.rick_technology.client.gun;

/** Transient display clock. A tier change alters the integrated speed without resetting any strand. */
public final class CoreMotion {
    final float[] ages = new float[CoreGeometry.LANES], seeds = new float[CoreGeometry.LANES];
    private double phase=2.31, strength=1;
    private int tier=5;

    public static int tierFor(int ordinary,int capacity) {
        return cn.zzydd.mcmod.rick_technology.api.GunFluidView.tier(ordinary,capacity);
    }
    public void balance(int ordinary,int capacity) { tier=tierFor(ordinary,capacity); }
    void start(int ordinary,int capacity,double initialPhase) {
        balance(ordinary,capacity);strength=.16+.84*tier/5;phase=initialPhase;advance(0);
    }
    float intensity(){return (float)strength;}
    float waveTime(){return (float)(phase%(Math.PI*64));}
    float foldCycle(){return (float)((phase/.625)%1.0);}

    public void advance(double seconds) {
        double target=.16+.84*tier/5, delta=strength-target;
        // Integrate the exponential slew analytically so capture and live frames follow the same curve.
        double retain=Math.exp(-seconds/.095);
        phase+=target*seconds+delta*.095*(1-retain);
        strength=target+delta*retain;
        for(int i=0;i<ages.length;i++){
            double a=.72+.33*random(113+i), b=.73+.40*random(63+i);
            double local=phase+i*.417, pair=Math.floor(local/(a+b)), offset=local-pair*(a+b);
            boolean first=offset<a;
            ages[i]=(float)(first?offset/a:(offset-a)/b);
            seeds[i]=(float)(16+87*random(((long)pair*2+(first?0:1))*131+i*719L));
        }
    }
    private static double random(long key){
        long n=(key^(key>>>30))*0xbf58476d1ce4e5b9L;
        n=(n^(n>>>27))*0x94d049bb133111ebL;
        return ((n^(n>>>31))>>>11)*0x1.0p-53;
    }
}
