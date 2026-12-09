package team.luxinfine.forge.mc1_12.util.json;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import team.luxinfine.forge.mc1_12.util.json.version.Library;
import team.luxinfine.forge.mc1_12.util.json.version.Version;

import java.io.File;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class UserdevVersionTest
{
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void userdevStreamInheritsVanillaLibrariesLikeTheExtractedDescriptor() throws Exception
    {
        File root = folder.getRoot();
        File vanilla = folder.newFile("1.12.2.json");
        Files.write(vanilla.toPath(), ("{\"assetIndex\":{\"id\":\"1.12\"},"
                + "\"libraries\":[{\"name\":\"com.google.guava:guava:21.0\"}]}").getBytes(StandardCharsets.UTF_8));
        String devJson = "{\"libraries\":[{\"name\":\"net.minecraft:launchwrapper:1.12\"}]}";
        File extracted = folder.newFile("dev.json");
        Files.write(extracted.toPath(), devJson.getBytes(StandardCharsets.UTF_8));

        Version cold = JsonFactory.loadVersion(new StringReader(devJson), "1.12.2", root);
        Version warm = JsonFactory.loadVersion(extracted, "1.12.2", root);
        List<String> libraries = cold.getLibraries().stream().map(Library::getArtifactName).collect(Collectors.toList());
        assertTrue(libraries.contains("com.google.guava:guava:21.0"));
        assertTrue(libraries.contains("net.minecraft:launchwrapper:1.12"));
        assertEquals(warm.getLibraries().stream().map(Library::getArtifactName).collect(Collectors.toList()), libraries);
        assertEquals("1.12", cold.assetIndex.id);
    }
}
