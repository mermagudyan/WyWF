package com.wywf.search;

import net.minecraft.world.level.levelgen.DensityFunction;

interface MutableDensityLeaf extends DensityFunction {
    // 26.1 calls mapAll directly, 26.2 also exposes mapChildren
    default DensityFunction mapChildren(Visitor visitor) { return this; }
    @Override default DensityFunction mapAll(Visitor visitor) { return visitor.apply(this); }
}
