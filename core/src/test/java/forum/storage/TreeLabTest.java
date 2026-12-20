package forum.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;

class TreeLabTest {

    @Test
    void showsHowTheTreeGrowsAndShrinks() throws IOException {
        TreeLab lab = new TreeLab(3);
        for (int key : new int[] {10, 20, 30}) {
            assertTrue(lab.add(key));
        }
        assertFalse(lab.add(10));
        assertEquals(1, lab.nodes().size());

        lab.add(40);
        List<TreeNode> nodes = lab.nodes();
        assertEquals(List.of("30"), nodes.get(0).keys());
        assertEquals(List.of("10", "20"), nodes.get(1).keys());
        assertEquals(List.of("30", "40"), nodes.get(2).keys());
        assertEquals(List.of(nodes.get(1).page(), nodes.get(2).page()), nodes.get(0).children());
        assertEquals(List.of(nodes.get(0), nodes.get(2)), lab.pathTo(40));

        for (int key : new int[] {10, 20, 30}) {
            assertTrue(lab.remove(key));
        }
        assertEquals(1, lab.nodes().size());
        assertFalse(lab.remove(10));
        assertEquals(List.of("40"), lab.nodes().get(0).keys());
    }
}
