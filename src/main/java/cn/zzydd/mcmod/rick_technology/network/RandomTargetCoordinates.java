package cn.zzydd.mcmod.rick_technology.network;

import java.util.random.RandomGenerator;

/** Selects block centers in the intersection of inclusive world bounds and a three-dimensional radius. */
final class RandomTargetCoordinates {
    record Position(int x,int y,int z) {}

    record Axis(int min,int max) {
        boolean empty() { return min>max; }
        int nearest(double point) { return Math.min(max,Math.max(min,(int)Math.floor(point))); }
        int sample(RandomGenerator random) { return (int)random.nextLong(min,(long)max+1); }

        Axis within(double point,double distance) {
            return new Axis(Math.max(min,(int)Math.ceil(point-distance-.5)),
                    Math.min(max,(int)Math.floor(point+distance-.5)));
        }
    }

    static Position sample(RandomGenerator random,double x,double y,double z,int range,Axis xs,Axis ys,Axis zs) {
        if(xs.empty()||ys.empty()||zs.empty())return null;
        if(range==0)return new Position(xs.sample(random),ys.sample(random),zs.sample(random));

        int nearX=xs.nearest(x),nearY=ys.nearest(y),nearZ=zs.nearest(z);
        double dx=squared(nearX,x),dy=squared(nearY,y),dz=squared(nearZ,z),limit=(double)range*range;
        if(dx+dy+dz>limit)return null;

        // Tighten each axis using the closest coordinates on the other two axes. In a distant
        // dimension the legal slice can be thin even with a large radius.
        xs=xs.within(x,Math.sqrt(limit-dy-dz));
        ys=ys.within(y,Math.sqrt(limit-dx-dz));
        zs=zs.within(z,Math.sqrt(limit-dx-dy));
        if(range<=3){
            Position selected=null;
            int candidates=0;
            for(int a=xs.min();a<=xs.max();a++)for(int b=ys.min();b<=ys.max();b++)for(int c=zs.min();c<=zs.max();c++){
                if(squared(a,x)+squared(b,y)+squared(c,z)<=limit && random.nextInt(++candidates)==0)
                    selected=new Position(a,b,c);
            }
            return selected;
        }

        for(int attempt=0;attempt<128;attempt++){
            int a=xs.sample(random),b=ys.sample(random),c=zs.sample(random);
            if(squared(a,x)+squared(b,y)+squared(c,z)<=limit)return new Position(a,b,c);
        }
        // A bounded fallback samples a legal line through the nearest point if rejection sampling misses.
        return switch(random.nextInt(3)){
            case 0 -> new Position(xs.sample(random),nearY,nearZ);
            case 1 -> new Position(nearX,ys.sample(random),nearZ);
            default -> new Position(nearX,nearY,zs.sample(random));
        };
    }

    private static double squared(int block,double coordinate) {
        double distance=block+.5-coordinate;
        return distance*distance;
    }

    private RandomTargetCoordinates() {}
}
