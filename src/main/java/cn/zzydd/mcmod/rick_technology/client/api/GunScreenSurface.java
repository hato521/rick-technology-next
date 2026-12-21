package cn.zzydd.mcmod.rick_technology.client.api;

import cn.zzydd.mcmod.rick_technology.api.GunMounts.Point;

/**
 * 3D 屏面，坐标在 OBJ 原始空间（显示变换及左手镜像之前）。center 取露出部分的中心，
 * right 和 down 是字形向右、向下的两个正交单位向量，正面法线为 down × right。
 * 请把中心略置于玻璃之外，避免文字与玻璃共面。只定义平面不会启用读数，需同时传入 Area。
 * @see GunModelDefinition.Builder#screen
 * @see RickTechnologyClientApi#registerGunScreen
 */
public record GunScreenSurface(Point center, Point right, Point down) {
    /** 屏面局部的可用区域，宽高单位与模型相同。边框、长宽比和特殊字体的微调由作者负责。 */
    public record Area(float width, float height) {}

    boolean valid(Area area) {
        return area != null && area.width() >= .0001f && area.height() >= .0001f
                && area.width() <= 64 && area.height() <= 64
                && center != null && Math.abs(center.x())<=64 && Math.abs(center.y())<=64 && Math.abs(center.z())<=64
                && right != null && down != null && Math.abs(dot(right,right)-1) < .001f
                && Math.abs(dot(down,down)-1) < .001f && Math.abs(dot(right,down)) < .001f;
    }
    private static float dot(Point a,Point b){return a.x()*b.x()+a.y()*b.y()+a.z()*b.z();}
}
