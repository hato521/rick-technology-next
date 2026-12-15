package cn.zzydd.mcmod.rick_technology.client.screen;

import java.util.Objects;

/** Shared by the destructive controls on one screen. Rearranged rows cannot confirm a different target. */
public final class DeleteConfirmation<T> {
    private T target;
    private long revision;

    public boolean armed(T candidate,long version){
        return candidate!=null && candidate.equals(target) && revision==version;
    }
    public boolean click(T candidate,long version){
        Objects.requireNonNull(candidate);
        if(armed(candidate,version)){clear();return true;}
        target=candidate;revision=version;return false;
    }
    public void clear(){target=null;}
}
