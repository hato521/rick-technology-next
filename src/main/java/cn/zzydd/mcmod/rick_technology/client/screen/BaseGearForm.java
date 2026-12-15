package cn.zzydd.mcmod.rick_technology.client.screen;

import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import cn.zzydd.mcmod.rick_technology.config.GearSettings;
import cn.zzydd.mcmod.rick_technology.config.PortalVisualConfig;
import cn.zzydd.mcmod.rick_technology.config.SoundPhysicsCompatibility;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.mcmod.rick_technology.network.RecordingPacket;
import cn.zzydd.mcmod.rick_technology.portal.PortalStyle;

import java.util.List;

final class BaseGearForm {
    static GearOverlay.Form create(PortalGunTier tier){
        var form=new GearOverlay.Form(GearPreferences::save);
        var game=form.page("个人玩法");
        follow(game,"lifetime","门能留多久","秒。留空跟随服务器，当前为 "+ServerConfig.maxPortalOpenTicks()/20+" 秒。",5,360);
        follow(game,"open","开门时间","5～40 游戏刻。20 刻约一秒；留空跟随服务器。",5,40);
        follow(game,"close","关门时间","5～40 游戏刻。两端采用开枪时的设定；留空跟随服务器。",5,40);
        follow(game,"transfer","每次抽灌量","站立时转移的次数，潜行一次转移能装下的最大量。留空跟随服务器。",1,10000);
        String randomField=GearSettings.randomRangeField(tier);
        int serverRange=ServerConfig.randomTargetRange(tier);
        int personalRange=GearSettings.parseRandomRange(GearPreferences.read(randomField,""));
        String randomTip="当前枪色的三维半径（格）。填正整数可缩小范围，留空跟随服务器。"
                +(serverRange==0?"服务器当前范围为目标维度世界边界。":"超过服务器的 "+serverRange+" 格上限时，按服务器上限抽取。");
        game.number(randomField,"随机坐标范围",randomTip,personalRange==0?"":Integer.toString(personalRange),"",1,Integer.MAX_VALUE,true,true);
        var limits=form.page("门对额度");
        pairLimit(limits,"bluePairs","蓝门个人上限",PortalStyle.BLUE);
        pairLimit(limits,"greenPairs","绿门个人上限",PortalStyle.GREEN);
        pairLimit(limits,"yellowPairs","黄门个人上限",PortalStyle.YELLOW);
        var local=form.page("本机设置");
        local.choice("auto","自动保存坐标",List.of("编辑坐标后，点确认保存。","编辑结束后自动保存坐标。"),
                GearPreferences.autoSave()?1:0,0,"关闭","开启");
        local.choice(GearPreferences.AUTO_SETTINGS,"自动保存设置",List.of("修改齿轮设置后，点保存应用。","编辑结束后自动应用齿轮设置。"),
                GearPreferences.autoSettings()?1:0,0,"关闭","开启");
        ConsoleAppearance.addSetting(local);
        local.choice("quality","传送门画质",List.of("本机绘制 48×48 像素卷纹和动态亮斑，支持三层调色。","本机绘制简化卷纹和动态门缘。",
                "本机绘制分层卷纹和动态门缘；还会增强卷纹亮脊和外圈高光。","本机还会绘制细小的亮纹与纹理变化；还会增强卷纹亮脊和外圈高光。"),
                GearPreferences.quality(),3,"像素","低","中","高");
        local.choice("transit","穿门效果",List.of("","减弱穿门时的波纹与亮边。","以标准强度显示穿门波纹与亮边。","加强穿门时的波纹与亮边。"),
                GearPreferences.transit(),2,"关闭","柔和","完整","增强");
        var controls=form.page("关门与描边");
        controls.choice(PortalVisualConfig.CLOSE_MODE_KEY,"关门模式",List.of(PortalVisualConfig.CLOSE_MODE_HELP,
                "关闭自己最早开启的一对门，可跨维度。","关闭自己最后开启的一对门，可跨维度。",""),
                PortalVisualConfig.closeMode().ordinal(),PortalVisualConfig.CloseMode.VIEW.ordinal(),"视角选门","先开先关","后开先关","一键全关");
        controls.choice(PortalVisualConfig.CLOSE_GESTURE_KEY,"关门按键",List.of("点按后立刻封住通行，门按原时长收拢。",
                "按住后门开始收拢，剩余门面仍可通行。合拢前松开，按原速倒放刚才的关门动作。"),
                PortalVisualConfig.closeGesture().ordinal(),PortalVisualConfig.CloseGesture.TAP.ordinal(),"点按","长按");
        controls.choice(PortalVisualConfig.OUTLINE_MODE_KEY,"传送门描边",List.of("",
                PortalVisualConfig.OUTLINE_HELP+"。预览下次单关的目标。一键全关时只预览视野选出的门。",
                PortalVisualConfig.OUTLINE_HELP+"。描出本维度已追踪到的所有本人门。"),
                PortalVisualConfig.outlineMode().ordinal(),PortalVisualConfig.OutlineMode.OFF.ordinal(),"关闭","透视当前门","透视全部门");
        var name=switch(tier){case PROTOTYPE->"蓝门";case RICK->"绿门";case EVIL_MORTY->"黄门";};
        var face=form.page(name+"配色");String prefix=tier.name()+".";
        face.paletteTier=tier;
        String colorTip="点选这一层后拖动色图，或输入 #RRGGBB。填 AUTO 恢复原色。";
        face.color(prefix+"base","底色",colorTip+"穿门波纹取底色。",GearPreferences.color(tier,0));
        face.color(prefix+"surface","卷纹",colorTip,GearPreferences.color(tier,1));
        face.color(prefix+"highlight","高光",colorTip,GearPreferences.color(tier,2));
        var pattern=form.page(name+"纹样");
        pattern.number(prefix+"speed","转速","0.5～2 倍，1 为原速。",GearPreferences.read(prefix+"speed","1"),"1",.5,2,false,false);
        pattern.choice(prefix+"variation","纹样变化","",choice(prefix+"variation",1),1,"缓慢","标准","活跃");
        pattern.choice(prefix+"random","纹样起点",List.of("同一玩家每次开门使用固定起点。","每对新门随机选择起点，两端一致。"),choice(prefix+"random",0),0,"个人固定","每对门随机");
        var compat = form.page("模组兼容");
        if (SoundPhysicsCompatibility.available()) {
            compat.choice(SoundPhysicsCompatibility.KEY, "物理声效重置",
                    "适配 Sound Physics Remastered 1.5.1，修复走入传送门、紧急放行和探头时的声音卡顿。保存后重启客户端生效。",
                    PortalVisualConfig.soundPhysicsRequested() ? 1 : 0, 0, "关闭", "开启");
        } else {
            compat.action(() -> "物理声效重置 · 不可用", () -> "需要 Sound Physics Remastered " + SoundPhysicsCompatibility.VERSION,
                    () -> false, () -> {});
        }
        if(GearPreferences.administrator()){
            var admin=form.page("管理员");
            admin.choice("damage","普通门关门伤害",List.of("","关门可伤到门面上的生物和生存玩家。","关门伤害也作用于其他游戏模式的玩家。"),ServerConfig.portalClosingDamageMode().ordinal(),1,"关闭","常规","全部玩家");
            admin.action(()->RecordingPacket.clientState()==1?"●✦":"●",
                    ()->switch(RecordingPacket.clientState()){case 1->"点击结束录制";case 2->"正在录制";default->"录制日志";},
                    ()->RecordingPacket.clientState()!=2,RecordingPacket::toggle);
            if(RecordingPacket.canOpenFolder())admin.action("▰","打开日志文件夹",RecordingPacket::openFolder);
        }
        return form;
    }
    private static int choice(String key,int fallback){
        try{return Integer.parseInt(GearPreferences.read(key,""+fallback));}catch(NumberFormatException ex){return fallback;}
    }
    private static void follow(GearOverlay.Page page,String id,String title,String tip,int min,int max){
        page.number(id,title,tip,GearPreferences.read(id,""),"",min,max,true,true);
    }
    private static void pairLimit(GearOverlay.Page page,String id,String title,PortalStyle style){
        String tip="范围 1～100 对。小数截断，0 按 1。留空跟随服务器，当前服务器上限为 "
                +ServerConfig.portalPairLimit(style)+" 对。";
        page.number(id,title,tip,GearPreferences.read(id,""),"",0,Math.nextDown(101.0),false,true);
    }
    private BaseGearForm(){}
}
