package cn.zzydd.mcmod.rick_technology.api;

/** Immutable raw OBJ coordinates, before the item's display transform and left-hand mirror.
 * X decreases towards the emitter, Y is up. WeaponPoseGeometry and FailureSmokeGeometry use
 * the same muzzle and grip as the native shell; the server's projectile ray is independent.
 */
public record GunMounts(Point muzzle, Point grip, Point core, float coreTilt, float coreScale) {
    public record Point(float x,float y,float z){}
    public static final GunMounts GREEN=new GunMounts(new Point(-.34f,.475f,.5f),new Point(.88f,.18f,.5f),
            new Point(.19f,.698f,.5f),0,.232f);
    public static final GunMounts YELLOW=new GunMounts(new Point(-1.13f,.53f,.5f),new Point(1.025f,.18f,.5f),
            new Point(.27f,.816f,.5f),-24.5f,.205f);
    /** Ink stays inside the exposed glass x=.525..74383, clear of the original bezel.
     * The far edge is the intersection of the bezel slope and the receiver top. */
    public static final float SCREEN_SLOPE=.085f/.44f;
    public static final float SCREEN_COS=(float)(1/Math.sqrt(1+SCREEN_SLOPE*SCREEN_SLOPE));
    public static final float SCREEN_SIN=SCREEN_COS*SCREEN_SLOPE;
    public static final Point GREEN_SCREEN_CENTER=new Point(.634414f,.705f-(.634414f-.5f)*SCREEN_SLOPE,.5f);
    public static final float GREEN_SCREEN_INK_WIDTH=.39f,GREEN_SCREEN_INK_HEIGHT=.184f;
    public static GunMounts of(boolean yellow){return yellow?YELLOW:GREEN;}
}
