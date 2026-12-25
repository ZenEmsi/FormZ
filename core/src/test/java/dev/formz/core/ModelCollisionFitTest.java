package dev.formz.core;

import dev.formz.core.content.HeightMode;
import dev.formz.core.content.ModelCollisionFit;
import dev.formz.core.content.StructureSize;
import org.junit.Test;

import static org.junit.Assert.*;

public class ModelCollisionFitTest {
    @Test public void detectsThreeByTwoFootprint() throws Exception {
        var fit=ModelCollisionFit.fit(new double[]{0,0,0,3,1,2},StructureSize.SINGLE,HeightMode.FULL_BLOCK);
        assertEquals(new StructureSize(3,1,2),fit.size());
        assertEquals(3,fit.collision().maxX(),0);
        assertEquals(2,fit.collision().maxZ(),0);
    }

    @Test public void detectsTwoByThreeFootprintWithoutSwappingAxes() throws Exception {
        var fit=ModelCollisionFit.fit(new double[]{0,0,0,2,1,3},StructureSize.SINGLE,HeightMode.FULL_BLOCK);
        assertEquals(new StructureSize(2,1,3),fit.size());
        assertEquals(2,fit.collision().maxX(),0);
        assertEquals(3,fit.collision().maxZ(),0);
    }

    @Test public void preservesExistingLargerFootprintAndNeverGrowsHeight() throws Exception {
        var fit=ModelCollisionFit.fit(new double[]{0,0,0,3,4,2},new StructureSize(4,2,2),HeightMode.HALF_BLOCK);
        assertEquals(new StructureSize(4,2,2),fit.size());
        assertEquals(1,fit.collision().maxY(),0);
    }

    @Test public void shiftsNegativeModelBoundsAndFitsWithinSixBlockLimit() throws Exception {
        var fit=ModelCollisionFit.fit(new double[]{-1,0,-2,2,1,1},StructureSize.SINGLE,HeightMode.FULL_BLOCK);
        assertEquals(new StructureSize(3,1,3),fit.size());
        assertEquals(0,fit.collision().minX(),0);
        assertEquals(3,fit.collision().maxX(),0);
        assertEquals(0,fit.collision().minZ(),0);
        assertEquals(3,fit.collision().maxZ(),0);
    }
}
