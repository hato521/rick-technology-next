package cn.zzydd.mcmod.rick_technology.client.api;

import java.util.List;

/**
 * 可选检视曲线。主附属提供按键、插值、收势、手臂与中断；仅安装本体时数据保持休眠。
 * tick 从 0 开始，右手基准掌心 (0.17,-0.20,-0.74)，偏移单位为格，+X 右、+Y 上、+Z 朝向玩家。
 * 姿态以握把为轴，按视图空间 Z(roll)、Y(yaw)、X(pitch) 复合，角度制，左手自动镜像。
 * 最后一帧后由动作宿主交还当前手势。省略整个曲线时沿用宿主默认检视。
 */
public record GunInspectionClip(List<Key> keys) {
    public record Key(float tick, float x, float y, float z, float pitch, float yaw, float roll) {}

    public GunInspectionClip {
        keys = List.copyOf(keys);
        if (keys.size() < 2 || keys.size() > 1201 || keys.get(0).tick() != 0 || keys.get(keys.size()-1).tick() < 6)
            throw new IllegalArgumentException("Inspection needs keys starting at tick 0 and ending at tick 6..1200");
        float previous = -1;
        for (Key k : keys) {
            if (!(k.tick() > previous && k.tick() <= 1200)
                    || !(Math.abs(k.x())<=64 && Math.abs(k.y())<=64 && Math.abs(k.z())<=64)
                    || !(Math.abs(k.pitch())<=36000 && Math.abs(k.yaw())<=36000 && Math.abs(k.roll())<=36000))
                throw new IllegalArgumentException("Invalid inspection key " + k);
            previous = k.tick();
        }
    }
}
