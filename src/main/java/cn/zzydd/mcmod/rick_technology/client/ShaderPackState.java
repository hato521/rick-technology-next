package cn.zzydd.mcmod.rick_technology.client;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import net.minecraftforge.fml.ModList;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/** Optional Iris/Oculus API. Query the live pipeline so a pack toggle works without reopening the world. */
public final class ShaderPackState {
    private static final boolean OCULUS=ModList.get().isLoaded("oculus");
    private static final MethodHandle ACTIVE=lookup();
    private static boolean apiFailed;
    private ShaderPackState(){}
    private static MethodHandle lookup(){
        if(!OCULUS)return null;
        try{
            Class<?> api=Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Object instance=api.getMethod("getInstance").invoke(null);
            return MethodHandles.publicLookup().findVirtual(api,"isShaderPackInUse",MethodType.methodType(boolean.class)).bindTo(instance);
        }catch(ReflectiveOperationException|LinkageError failure){
            Diagnostics.warn("GUN_SHADER_PACK_API_UNAVAILABLE using native entity materials",failure);return null;
        }
    }
    public static boolean active(){
        if(ACTIVE==null||apiFailed)return OCULUS;
        try{return (boolean)ACTIVE.invokeExact();}
        catch(Throwable failure){
            apiFailed=true;Diagnostics.warn("GUN_SHADER_PACK_QUERY_FAILED using native entity materials",failure);return true;
        }
    }
}
