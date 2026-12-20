package forum.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;

class TreeScriptTest {

    private static String explain(String operations) throws IOException {
        return TreeScript.parse(operations, 3).run().explanation();
    }

    @Test
    void saysWhatEachOperationDid() throws IOException {
        assertTrue(explain("").contains("folha vazia"));
        assertTrue(explain("10,20").startsWith("Havia espaço"));
        assertTrue(explain("10,10").contains("já estava"));
        assertTrue(explain("10,-20").contains("não estava"));
        assertTrue(explain("10,20,30,40").contains("ganhou um nível"));
        assertTrue(explain("10,20,30,40,-10,-20").contains("pegou uma chave da vizinha"));
        assertTrue(explain("10,20,30,40,-10,-20,-30").contains("perdeu um nível"));
    }

    @Test
    void ignoresWhatIsNotAnOperationAndStopsAtALimit() {
        assertEquals(List.of(7, -8), TreeScript.parse("7,x,0,-8,1000,--1,,", 3).operations());
        assertEquals(60, TreeScript.parse("1,".repeat(500), 3).operations().size());
        assertEquals(5, TreeScript.parse("", 99).maxKeys());
    }

    @Test
    void anOperationReplacesTheStepsThatCameNext() {
        assertEquals("1,2,9", TreeScript.parse("1,2,3,4", 3).upTo(2).then(9).text());
    }

    @Test
    void drawsTheNodesOfALevelWithoutOverlap() throws IOException {
        for (String script : List.of(TreeScript.GROWING, TreeScript.SHRINKING)) {
            TreeScript whole = TreeScript.parse(script, 3);
            for (int step = 0; step <= whole.operations().size(); step++) {
                TreeDrawing drawing = whole.upTo(step).run().drawing();
                for (TreeDrawing.Box a : drawing.boxes()) {
                    assertTrue(a.x() >= 0 && a.x() + a.width() <= drawing.width());
                    for (TreeDrawing.Box b : drawing.boxes()) {
                        boolean apart = a.x() + a.width() < b.x() || b.x() + b.width() < a.x();
                        assertTrue(a == b || a.y() != b.y() || apart, script + " at " + step);
                    }
                }
            }
        }
    }
}
