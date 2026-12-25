package dev.formz.core;

import dev.formz.core.content.Box;
import dev.formz.core.content.DefinitionParser;
import dev.formz.core.content.HeightMode;
import dev.formz.core.content.ModelCollisionFit;
import dev.formz.core.content.StructureSize;
import dev.formz.core.io.Json;
import org.junit.Test;

import static org.junit.Assert.*;

public class ModelCollisionFitTest {
    private static void assertBox(double[] expected,Box box) {
        assertArrayEquals(expected,new double[]{box.minX(),box.minY(),box.minZ(),box.maxX(),box.maxY(),box.maxZ()},1e-9);
    }

    @Test public void staysOnAModelThatReachesPastTheNegativeSide() throws Exception {
        double[] bed={0,0,-1,1,.5625,1};
        var fit=ModelCollisionFit.fit(bed,StructureSize.SINGLE,HeightMode.FULL_BLOCK);
        assertBox(bed,fit.collision());
        assertFalse(fit.clipped());
    }

    @Test public void staysOnACentredModel() throws Exception {
        double[] centred={-.5,0,-.5,.5,1,.5};
        assertBox(centred,ModelCollisionFit.fit(centred,StructureSize.SINGLE,HeightMode.FULL_BLOCK).collision());
    }

    @Test public void trimsWhatIsMoreThanOneBlockOutside() throws Exception {
        var fit=ModelCollisionFit.fit(new double[]{-2,0,0,3,1,1},StructureSize.SINGLE,HeightMode.FULL_BLOCK);
        assertBox(new double[]{-1,0,0,2,1,1},fit.collision());
        assertTrue(fit.clipped());
    }

    @Test public void neverGrowsHeight() throws Exception {
        var fit=ModelCollisionFit.fit(new double[]{0,0,0,3,4,2},new StructureSize(4,2,2),HeightMode.HALF_BLOCK);
        assertBox(new double[]{0,0,0,3,1,2},fit.collision());
    }

    @Test public void fittedBoxLoadsWithoutChangingDimensions() throws Exception {
        var box=ModelCollisionFit.fit(new double[]{0,0,-1,1,.5625,1},StructureSize.SINGLE,HeightMode.FULL_BLOCK).collision();
        var definition=DefinitionParser.block(Json.parseObject(
                "{\"id\":\"bed\",\"name\":\"Bed\",\"texture\":\"textures/bed.png\",\"collision\":[[0,0,-1,1,0.5625,1]]}","bed"));
        assertEquals(box,definition.collision().get(0));
    }
}
