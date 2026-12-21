package cn.zzydd.mcmod.rick_technology.client.api;

import cn.zzydd.mcmod.rick_technology.api.GunModels;
import cn.zzydd.mcmod.rick_technology.api.GunMounts;
import cn.zzydd.mcmod.rick_technology.api.GunMounts.Point;
import cn.zzydd.mcmod.rick_technology.client.api.GunInspectionClip.Key;
import net.minecraft.resources.ResourceLocation;
import java.util.ArrayList;
import java.util.List;
import static cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier.*;

/** Standalone JVM. Forge gameplay, real resource reload and multiplayer are tested separately. */
public final class GunModelContractTest {
    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }
    private static void invalid(Runnable action) {
        try {action.run();}
        catch (IllegalArgumentException expected) {return;}
        throw new AssertionError("Registration or data should have been rejected");
    }
    private static final List<String> failures = new ArrayList<>();
    private static void regression(String name,Runnable test) {
        try {test.run();System.out.println("PASS "+name);}
        catch (RuntimeException|AssertionError ex) {
            failures.add(name);
            System.err.println("FAIL "+name+" "+ex);
        }
    }
    public static void main(String[] args) {
        var shared = ResourceLocation.tryParse("example:lab");
        var independent = ResourceLocation.tryParse("other:lab");
        var body = ResourceLocation.tryParse("example:item/portal_gun/lab/body");
        GunModels.register(shared,RICK,EVIL_MORTY);
        check(GunModels.supports(shared,RICK) && GunModels.supports(shared,EVIL_MORTY));
        check(!GunModels.supports(shared,PROTOTYPE) && !GunModels.supports(GunModels.GARAGE,EVIL_MORTY));
        invalid(()->GunModels.register(shared,RICK));
        invalid(()->GunModels.register(GunModels.CLASSIC,RICK));
        invalid(()->GunModels.register(independent,PROTOTYPE));
        invalid(()->GunClientModels.register(GunModelDefinition.builder(independent).body(body).mounts(GunMounts.GREEN).build()));
        GunModels.register(independent,RICK);
        var normal = GunModelDefinition.builder(independent).body(body).mounts(GunMounts.GREEN).build();
        GunClientModels.register(normal);
        invalid(()->GunClientModels.register(normal));
        check(normal.icon().equals(body) && normal.inspection()==null && normal.spin()==GunSpinProfile.DEFAULT);
        check(normal.screen()==null && normal.area()==null);
        check(normal.forBake()!=normal && normal.forBake().equals(normal));

        var plane = new GunScreenSurface(new Point(.42f,.47f,.2f),new Point(1,0,0),new Point(0,-1,0));
        var area = new GunScreenSurface.Area(.22f,.14f);
        check(plane.valid(area) && !plane.valid(null));
        check(!plane.valid(new GunScreenSurface.Area(.12f,Float.NaN)));
        check(!new GunScreenSurface(plane.center(),plane.right(),plane.right()).valid(area));
        var frames = new ArrayList<>(List.of(new Key(0,0,0,0,0,0,0),new Key(20,.04f,0,0,5,7,6)));
        var clip = new GunInspectionClip(frames);
        frames.clear();
        check(clip.keys().size()==2);
        invalid(()->new GunInspectionClip(List.of(clip.keys().get(0),new Key(11,0,0,0,1,1,1), new Key(11,0,0,0,2,2,2))));
        invalid(()->new GunInspectionClip(List.of(clip.keys().get(0),new Key(20,0,Float.NaN,0,1,1,1))));
        invalid(()->new GunSpinProfile(0,Float.MAX_VALUE,0));
        var custom = GunModelDefinition.builder(shared).body(body).mounts(GunMounts.GREEN)
                .screen(plane,area).core(GunModelDefinition.Core.ENERGY_ONLY).inspection(clip).build();
        GunClientModels.register(custom);
        check(custom.screen()==plane && custom.area()==area && custom.inspection()==clip);
        check(BuiltinGunModels.CLASSIC.screen()!=null && BuiltinGunModels.CLASSIC.inspection()==null);
        check(BuiltinGunModels.GARAGE.screen()==null && BuiltinGunModels.GARAGE.inspection()!=null);
        // ResourceLocation accepts several strings that are not safe file paths. A public model
        // must survive a round trip through NBT, model baking and the cabinet's stable ID list.
        regression("model-path-traversal",()->invalid(()->GunModels.register(ResourceLocation.tryParse("example:../shared"),RICK)));
        regression("empty-path-segment",()->invalid(()->GunModels.register(ResourceLocation.tryParse("example:one//lab"),RICK)));
        regression("inventory-variant-as-id",()->invalid(()->GunModels.register(
                new net.minecraft.client.resources.model.ModelResourceLocation(shared,"inventory"),RICK)));
        regression("malformed-body",()->invalid(()->GunModelDefinition.builder(independent)
                .body(ResourceLocation.tryParse("other:item/../body")).mounts(GunMounts.GREEN).build()));
        regression("malformed-icon",()->invalid(()->GunModelDefinition.builder(independent)
                .body(body).icon(ResourceLocation.tryParse("other:/missing")).mounts(GunMounts.GREEN).build()));
        regression("malformed-name-in-definition",()->invalid(()->GunModelDefinition.builder(ResourceLocation.tryParse("example:"))
                .body(body).mounts(GunMounts.GREEN).build()));
        regression("no-classic-screen-on-garage",()->check(BuiltinGunModels.GARAGE.screen()==null));
        regression("classic-core-on-garage",()->check(BuiltinGunModels.GARAGE.core()==BuiltinGunModels.CLASSIC.core()));
        cabinetCases(shared,independent,body,plane,area);
        finish();
    }

    private static void cabinetCases(ResourceLocation shared,ResourceLocation independent,ResourceLocation body,
                                     GunScreenSurface plane,GunScreenSurface.Area area) {
        regression("cabinet-offer-needs-green",()->invalid(()->GunModels.offerInCabinet(GunModels.YELLOW,(p,g)->true)));
        regression("cabinet-offer-needs-registration",()->invalid(()->GunModels.offerInCabinet(
                ResourceLocation.tryParse("example:unknown"),(player,gun)->true)));
        regression("cabinet-disallows-replacement",()->{
            GunModels.offerInCabinet(shared,(player,gun)->false);
            invalid(()->GunModels.offerInCabinet(shared,(player,gun)->true));
            invalid(()->GunModels.offerInCabinet(GunModels.CLASSIC,(player,gun)->true));
        });
        regression("public-display-opt-in",()->{
            var before=GunModels.publicDisplayModels();
            check(before.equals(List.of(GunModels.CLASSIC,GunModels.GARAGE)));
            check(!GunModels.publicDisplay(shared) && !GunModels.publicDisplay(independent));
            invalid(()->GunModels.offerInCabinet(shared,(player,gun)->true,true));
            invalid(()->GunModels.offerInCabinet(GunModels.YELLOW,(player,gun)->true,true));
            // 可公开陈列不等于玩家可以选择。构建公共清单时禁止求值玩家的私有条件。
            GunModels.offerInCabinet(independent,(player,gun)->{throw new AssertionError("private check");},true);
            check(GunModels.publicDisplay(independent) && !GunModels.publicDisplay(shared));
            check(before.size()==2 && GunModels.publicDisplayModels().size()==3);
        });
        regression("public-display-order-and-immutability",()->{
            var first=ResourceLocation.tryParse("a:visible");
            GunModels.register(first,RICK);
            GunModels.offerInCabinet(first,(p,g)->false,true);
            var visible=GunModels.publicDisplayModels();
            check(visible.equals(List.of(GunModels.CLASSIC,GunModels.GARAGE,first,independent)));
            try {visible.clear();throw new AssertionError("mutable public model list");}
            catch(UnsupportedOperationException expected) {check(!GunModels.publicDisplay(null));}
        });
        regression("oversize-id",()->invalid(()->GunModels.register(ResourceLocation.tryParse("a:"+"a".repeat(255)),RICK)));
        regression("valid-256-character-id",()->GunModels.register(ResourceLocation.tryParse("a:"+"a".repeat(254)),RICK));
        regression("broken-rotation",()->invalid(()->GunModelDefinition.builder(independent).body(body)
                .mounts(new GunMounts(GunMounts.GREEN.muzzle(),GunMounts.GREEN.grip(),GunMounts.GREEN.core(),
                        Float.NaN,.2f)).build()));
        regression("parallel-axes-disable-screen",()->check(!new GunScreenSurface(plane.center(),
                new Point(1,0,0),new Point(-1,0,0)).valid(area)));
    }

    private static void finish() {
        if (!failures.isEmpty()) throw new AssertionError(failures);
        System.out.println("GUN_MODEL_CONTRACT_PASS");
    }
}
