package cn.zzydd.mcmod.rick_technology.network;

import cn.zzydd.mcmod.rick_technology.api.GunDisplay.Art;
import cn.zzydd.mcmod.rick_technology.api.GunDisplay.Page;
import cn.zzydd.mcmod.rick_technology.api.GunScreenOptions;
import cn.zzydd.mcmod.rick_technology.api.GunScreenOptions.Personal;
import net.minecraft.resources.ResourceLocation;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** Per hand. A numeric update retains the reading's key. Only a committed operation
 * takes focus; priorities resolve competing passive readings, and idle draws ignore all ranks. */
final class DisplayRotation {
    static final int IDLE=300, DWELL=160;
    private static final Page WUBBA_LUBBA_DUB_DUB=Page.lowIcon(
            new ResourceLocation("rick_technology","textures/item/portal_gun/screen_wubba_lubba_dub_dub.png"));
    private static final List<Page> FACES=List.of(Page.text(":)"),Page.glyph(Art.SLEEP),Page.text("^_^"),
            Page.text("o_o"),Page.text("-_-"),Page.text("<(ºOº)>"),Page.text("(>ᴀ<)"),
            Page.text("(_0u0J)"),Page.text("(^·w·^)"),Page.text("o_O"),Page.text("૮ ˶ᵔ ᵕ ᵔ˶"),WUBBA_LUBBA_DUB_DUB);
    private final LinkedHashSet<ResourceLocation> recent=new LinkedHashSet<>();
    private ResourceLocation selected, focus;
    private Page lastPage, face;
    private long idleAt, nextPage;
    private boolean idle, covered, reequipped;
    private Personal applied;

    void equip(long now) {
        recent.clear();
        focus=null;
        reequipped=true;
        covered=false;
        wake(now);
    }
    void wake(long now) {
        idleAt=now+IDLE;
        idle=false;
        face=null;
    }
    void cover(long now) {
        if (!covered) focus=null;
        covered=true;
        wake(now);
    }
    void operate(ResourceLocation key,long now) {
        recent.remove(key);
        recent.add(key);
        focus=key;
        reequipped=false;
        wake(now);
    }
    void balances(List<ResourceLocation> changed,Personal options,long now) {
        // If the visible useful page changed, let the player see its new number.
        ResourceLocation key=null;
        if (selected!=null && face==null && !covered && changed.contains(selected)) key=selected;
        if (key==null) for (var entry:changed)
            if (key==null || options.rank(entry)>options.rank(key)) key=entry;
        if (key!=null) operate(key,now);
    }
    Page select(Map<ResourceLocation,Page> pages,long now,Personal options) {
        if (pages.isEmpty()) throw new IllegalArgumentException("Missing native gun readings");
        covered=false;
        if (applied!=options && !Objects.equals(applied,options)) {
            if (applied!=null) { focus=null; wake(now); }
            applied=options;
        }
        if (now>=idleAt) {
            if (!idle || now>=nextPage || face==null && !pages.containsKey(selected)) {
                draw(pages,options);
                nextPage=now+DWELL;
            }
            idle=true;
        } else {
            recent.retainAll(pages.keySet());
            if (focus!=null && !pages.containsKey(focus)) focus=null;
            selected=focus!=null?focus:passive(pages,options);
        }
        reequipped=false;
        lastPage=face!=null?face:pages.get(selected);
        return lastPage;
    }
    private ResourceLocation passive(Map<ResourceLocation,Page> pages,Personal options) {
        ResourceLocation best=null, alternate=null;
        int rank=-1;
        boolean passed=false;
        for (var key:pages.keySet()) {
            int candidate=options.rank(key);
            if (candidate>rank) { best=key; rank=candidate; alternate=null; }
            if (candidate==rank && passed && alternate==null) alternate=key;
            if (key.equals(selected)) passed=true;
        }
        if (reequipped) return alternate==null?best:alternate;
        if (selected!=null && pages.containsKey(selected) && options.rank(selected)==rank) best=selected;
        for (var key:recent) if (options.rank(key)==rank) best=key;
        return best;
    }
    private void draw(Map<ResourceLocation,Page> pages,Personal options) {
        // Key deduplication prevents FE(x) followed by FE(y); visual deduplication prevents a
        // custom face identical to a built-in or a current one-line reading getting extra weight.
        var candidates=new ArrayList<Map.Entry<ResourceLocation,Page>>();
        var seen=new HashSet<Page>();
        for (var entry:pages.entrySet()) {
            if (face==null && entry.getKey().equals(selected)) {
                seen.add(visual(entry.getValue()));
                continue;
            }
            offer(candidates,seen,entry.getKey(),entry.getValue());
        }
        for (Page builtin:FACES) offer(candidates,seen,null,builtin);
        for (Page custom:options.faces()) offer(candidates,seen,null,custom);
        // Weight only eligible, distinct pages. Excluding the previous page happens before the draw.
        long total=0;
        for (var candidate:candidates) total+=GunScreenOptions.idleWeight(candidate.getKey());
        long draw=ThreadLocalRandom.current().nextLong(total);
        for (var candidate:candidates) {
            draw-=GunScreenOptions.idleWeight(candidate.getKey());
            if (draw<0) {
                selected=candidate.getKey();
                face=selected==null?candidate.getValue():null;
                return;
            }
        }
    }
    private static Page visual(Page p) { return p.status()?new Page(p.art(),p.first(),p.second(),p.clock()):p; }
    private void offer(List<Map.Entry<ResourceLocation,Page>> candidates,Set<Page> seen,ResourceLocation key,Page page) {
        Page visible=visual(page);
        if (seen.add(visible) && (lastPage==null || !visible.equals(visual(lastPage))))
            candidates.add(new AbstractMap.SimpleImmutableEntry<>(key,page));
    }
}
