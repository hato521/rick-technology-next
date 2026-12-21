package cn.zzydd.mcmod.rick_technology.client.api;

/** 单圈转枪的侧转角（度）及抬手时掌心在视图空间的 Y/Z（格）。转轴仍取模型握把。 */
public record GunSpinProfile(float sideAngle, float palmY, float palmZ) {
    public static final GunSpinProfile DEFAULT = new GunSpinProfile(46, -.22f, -.91f);
    public GunSpinProfile {
        if (!(Math.abs(sideAngle)<=36000 && Math.abs(palmY)<=64 && Math.abs(palmZ)<=64))
            throw new IllegalArgumentException("Invalid gun spin profile " + sideAngle + ", " + palmY + ", " + palmZ);
    }
}
