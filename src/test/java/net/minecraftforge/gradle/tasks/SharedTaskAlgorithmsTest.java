package net.minecraftforge.gradle.tasks;

import net.minecraftforge.gradle.tasks.abstractutil.EtagDownload;
import net.minecraftforge.gradle.tasks.user.BinaryPatchData;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SharedTaskAlgorithmsTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void writesAllFiveSrgViewsWithoutChangingOrderOrDescriptors() throws Exception {
        File[] out = new File[5];
        for (int i = 0; i < out.length; i++) {
            out[i] = new File(folder.getRoot(), "mappings/" + i + ".srg");
        }
        SrgMappingWriter.write(
                Collections.singletonMap("a", "pkg"), Collections.singletonMap("a/A", "pkg/Game"),
                Collections.singletonMap("a/A/a", "pkg/Game/field_1_a"),
                Collections.singletonMap("a/A/b (La/A;)V", "pkg/Game/func_1_a (Lpkg/Game;)V"),
                m -> m.substring(0, m.indexOf(' ')),
                Collections.singletonMap("field_1_a", "field"), Collections.singletonMap("func_1_a", "method"),
                out[0], out[1], out[2], out[3], out[4]);
        assertLines(out[0], "PK: a pkg", "CL: a/A pkg/Game", "FD: a/A/a pkg/Game/field_1_a",
                "MD: a/A/b (La/A;)V pkg/Game/func_1_a (Lpkg/Game;)V");
        assertLines(out[1], "PK: a pkg", "CL: a/A pkg/Game", "FD: a/A/a pkg/Game/field",
                "MD: a/A/b (La/A;)V pkg/Game/method (Lpkg/Game;)V");
        assertLines(out[2], "CL: pkg/Game pkg/Game", "FD: pkg/Game/field_1_a pkg/Game/field",
                "MD: pkg/Game/func_1_a (Lpkg/Game;)V pkg/Game/method (Lpkg/Game;)V");
        assertLines(out[3], "CL: pkg/Game pkg/Game", "FD: pkg/Game/field pkg/Game/field_1_a",
                "MD: pkg/Game/method (Lpkg/Game;)V pkg/Game/func_1_a (Lpkg/Game;)V");
        assertLines(out[4], "PK: pkg a", "CL: pkg/Game a/A", "FD: pkg/Game/field a/A/a",
                "MD: pkg/Game/method (Lpkg/Game;)V a/A/b (La/A;)V");
    }

    private static void assertLines(File file, String... expected) throws IOException {
        List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
        assertArrayEquals(expected, lines.toArray(new String[0]));
    }

    @Test
    public void readsBinpatchRecordsWithAndWithoutOriginalClass() throws Exception {
        for (boolean exists : new boolean[]{true, false}) {
            byte[] patch = {1, 2, 3};
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (DataOutputStream record = new DataOutputStream(bytes)) {
                record.writeUTF("patch");
                record.writeUTF("a.A");
                record.writeUTF("pkg.Game");
                record.writeBoolean(exists);
                if (exists) record.writeInt(0x12345678);
                record.writeInt(patch.length);
                record.write(patch);
            }
            BinaryPatchData.read(new ByteArrayInputStream(bytes.toByteArray()), (name, source, target, original, crc, data) -> {
                assertEquals("patch", name);
                assertEquals("a.A", source);
                assertEquals("pkg.Game", target);
                assertEquals(exists, original);
                assertEquals(exists ? 0x12345678 : 0, crc);
                assertArrayEquals(patch, data);
                return null;
            });
        }
        assertEquals(1, BinaryPatchData.checksum(new byte[0]));
    }

    @Test
    public void retainsBodyAndEtagOnNotModifiedOrNotFound() throws Exception {
        File body = folder.newFile("version.json");
        File tag = new File(body.getParentFile(), "version.json.etag");
        String etag = "\"forge\"";
        assertEquals(200, EtagDownload.fetch(response(200, "", etag), body, "", "forge-test"));
        assertEquals(304, EtagDownload.fetch(response(304, etag, null), body, etag, "forge-test"));
        assertEquals(404, EtagDownload.fetch(response(404, etag, null), body, etag, "forge-test"));
        assertEquals("{}", new String(Files.readAllBytes(body.toPath()), StandardCharsets.UTF_8));
        assertEquals(etag, new String(Files.readAllBytes(tag.toPath()), StandardCharsets.UTF_8));
    }

    private static URL response(int status, String previousEtag, String nextEtag) throws Exception {
        return new URL(null, "http://localhost/test", new URLStreamHandler() {
            @Override
            protected URLConnection openConnection(URL url) {
                return new HttpURLConnection(url) {
                    @Override public void connect() {}
                    @Override public void disconnect() {}
                    @Override public boolean usingProxy() { return false; }
                    @Override public int getResponseCode() {
                        assertEquals(previousEtag, getRequestProperty("If-None-Match"));
                        assertEquals("forge-test", getRequestProperty("User-Agent"));
                        assertTrue(getInstanceFollowRedirects());
                        return status;
                    }
                    @Override public String getHeaderField(String name) { return nextEtag; }
                    @Override public InputStream getInputStream() {
                        assertEquals(200, status);
                        return new ByteArrayInputStream("{}".getBytes(StandardCharsets.UTF_8));
                    }
                };
            }
        });
    }
}
