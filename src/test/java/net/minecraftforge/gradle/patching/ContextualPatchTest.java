package net.minecraftforge.gradle.patching;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class ContextualPatchTest {
    private static final String PATCH = "--- a/Sample.java\n+++ b/Sample.java\n"
            + "@@ -1,2 +1,2 @@\n public final class Sample {\n-    int x;\n+    int y;\n";

    @Test
    public void preservesVersionSpecificMatching() throws Exception {
        Source legacy = new Source("class Sample {");
        assertEquals(ContextualPatch.PatchStatus.Failure,
                ContextualPatch.create(PATCH, legacy).setAccessC14N(true).patch(false).get(0).getStatus());
        assertEquals("    int x;", legacy.lines.get(1));

        Source modern = new Source("class Sample {");
        ContextualPatch.create(PATCH, modern).ignoreModifierDifferences().patch(false);
        assertEquals(Arrays.asList("class Sample {", "    int y;"), modern.lines);

        Source exact = new Source("public final class Sample {");
        ContextualPatch.create(PATCH, exact).setAccessC14N(true).patch(false);
        assertEquals("    int y;", exact.lines.get(1));
    }

    private static final class Source implements ContextualPatch.IContextProvider {
        private List<String> lines;

        private Source(String declaration) {
            lines = new ArrayList<>(Arrays.asList(declaration, "    int x;"));
        }

        @Override public List<String> getData(String target) { return lines; }
        @Override public void setData(String target, List<String> data) { lines = data; }
    }
}
