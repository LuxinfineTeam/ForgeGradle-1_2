package net.minecraftforge.gradle.tasks;

import com.google.common.io.ByteStreams;
import net.minecraftforge.gradle.delayed.DelayedFile;
import org.gradle.api.DefaultTask;
import org.gradle.api.Task;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Aligns the cached decompiled sources with the access flags of the actual
 * AT-applied binary jar.
 *
 * <p>AT rules are not interpreted as text here. The clean main jar and the
 * AT-applied main jar are compared with ASM; only members whose bytecode
 * access flags really changed are rewritten in the corresponding .java
 * declaration. Rules that FML/SpecialSource ignore (downgrades, missing
 * members, unresolved mappings, etc.) therefore never produce misleading
 * source code.</p>
 *
 * <p>The declarations themselves are edited with JDT AST rewriter, loaded from
 * an isolated classloader with unsigned copies of the Eclipse jars. This
 * avoids the signer conflict between the signed Eclipse jars and Gradle's
 * instrumented buildscript classloader.</p>
 */
@UntrackedTask(because = "Applies project access transformers to a cached sources jar")
public class ApplyAccessTransformersToSourcesTask extends DefaultTask {
    private static final int VISIBILITY_MASK = Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED | Opcodes.ACC_PRIVATE;

    private static final String HELPER_CLASS = "net.minecraftforge.gradle.tasks.JdtSourceAccessRewriter";

    private DelayedFile inJar;
    private DelayedFile cleanJar;
    private DelayedFile atJar;
    private DelayedFile outJar;

    private final ArrayList<DelayedFile> ats = new ArrayList<>();

    @InputFile
    @PathSensitive(PathSensitivity.NONE)
    public File getInJar() {
        return inJar.call();
    }

    public void setInJar(DelayedFile inJar) {
        this.inJar = inJar;
    }

    @InputFile
    @PathSensitive(PathSensitivity.NONE)
    public File getCleanJar() {
        return cleanJar.call();
    }

    public void setCleanJar(DelayedFile cleanJar) {
        this.cleanJar = cleanJar;
    }

    @InputFile
    @PathSensitive(PathSensitivity.NONE)
    public File getAtJar() {
        return atJar.call();
    }

    public void setAtJar(DelayedFile atJar) {
        this.atJar = atJar;
    }

    @OutputFile
    public File getOutJar() {
        return outJar.call();
    }

    public void setOutJar(DelayedFile outJar) {
        this.outJar = outJar;
    }

    @InputFiles
    @PathSensitive(PathSensitivity.NONE)
    public List<DelayedFile> getAts() {
        return ats;
    }

    public void addTransformer(Object... objects) {
        for (Object object : objects) {
            if (object instanceof File)
                ats.add(new DelayedFile(getProject(), ((File) object).getAbsolutePath()));
            else if (object instanceof String)
                ats.add(new DelayedFile(getProject(), (String) object));
            else if (object != null)
                ats.add(new DelayedFile(getProject(), object.toString()));
        }
    }

    @TaskAction
    public void doTask() throws IOException {
        rewrite(this, getInJar(), getCleanJar(), getAtJar(), getOutJar());
    }

    public static void rewrite(Task task, File in, File clean, File transformed, File out) throws IOException {
        out.getParentFile().mkdirs();
        Map<String, ClassChange> changes = diffArchives(clean, transformed);
        task.getLogger().info("AT sources bytecode diff: {} -> {}, {} class(es) changed",
                clean, transformed, changes.size());
        if (changes.isEmpty()) {
            Files.copy(in.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING);
            return;
        }

        Set<String> changedSources = new HashSet<>();
        for (String owner : changes.keySet()) {
            String name = owner.replace('.', '/');
            while (true) {
                changedSources.add(name + ".java");
                int nested = name.lastIndexOf('$');
                if (nested < 0) break;
                name = name.substring(0, nested);
            }
        }

        URLClassLoader jdtLoader = createJdtLoader(task);
        try {
            try (ZipFile zip = new ZipFile(in);
                 ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(out.toPath()))) {
                Enumeration<? extends ZipEntry> enumeration = zip.entries();
                byte[] buffer = new byte[32768];
                while (enumeration.hasMoreElements()) {
                    ZipEntry entry = enumeration.nextElement();
                    String name = entry.getName();
                    // Do not carry the old CRC, uncompressed size or compressed size into rewritten entries.
                    ZipEntry rewritten = new ZipEntry(name);
                    rewritten.setTime(entry.getTime());
                    output.putNextEntry(rewritten);
                    if (changedSources.contains(name) && !name.endsWith("package-info.java")) {
                        String className = name.substring(0, name.length() - ".java".length()).replace('/', '.');
                        String source = new String(readFully(zip.getInputStream(entry)), StandardCharsets.UTF_8);
                        output.write(applyChanges(task, source, className, changes, jdtLoader)
                                .getBytes(StandardCharsets.UTF_8));
                    } else {
                        try (InputStream input = zip.getInputStream(entry)) {
                            int read;
                            while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
                        }
                    }
                    output.closeEntry();
                }
            }
        } finally {
            if (jdtLoader != null) {
                try {
                    jdtLoader.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private static Map<String, ClassChange> diffArchives(File clean, File transformed) throws IOException {
        Map<String, ClassChange> changes = new HashMap<>();
        try (ZipFile before = new ZipFile(clean); ZipFile after = new ZipFile(transformed)) {
            Enumeration<? extends ZipEntry> entries = before.entries();
            while (entries.hasMoreElements()) {
                ZipEntry oldEntry = entries.nextElement();
                if (!oldEntry.getName().endsWith(".class")) continue;
                // AT processing preserves names. Compare one pair at a time instead of
                // retaining all declarations in both Minecraft JARs until the end.
                ZipEntry newEntry = after.getEntry(oldEntry.getName());
                if (newEntry == null) continue;
                byte[] oldBytes = readClassEntry(before, oldEntry);
                byte[] newBytes = readClassEntry(after, newEntry);
                if (Arrays.equals(oldBytes, newBytes)) continue;
                ClassReader original = new ClassReader(oldBytes);
                ClassChange change = diff(readAccess(original), readAccess(new ClassReader(newBytes)));
                if (!change.isEmpty()) changes.put(original.getClassName().replace('/', '.'), change);
            }
        }
        return changes;
    }

    private static ClassInfo readAccess(ClassReader reader) {
        ClassInfo info = new ClassInfo();
        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public void visit(int version, int access, String name, String signature,
                              String superName, String[] interfaces) {
                info.access = access;
            }

            @Override
            public void visitInnerClass(String name, String outerName, String innerName, int access) {
                if (name.equals(reader.getClassName())) info.access = access;
            }

            @Override
            public FieldVisitor visitField(int access, String name, String desc,
                                           String signature, Object value) {
                info.fields.put(name, access);
                return null;
            }

            @Override
            public MethodVisitor visitMethod(int access, String name, String desc,
                                             String signature, String[] exceptions) {
                if ("<clinit>".equals(name) || (access & (Opcodes.ACC_SYNTHETIC | Opcodes.ACC_BRIDGE)) != 0)
                    return null;
                info.methods.put(name + desc, access);
                return null;
            }
        }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return info;
    }

    private static ClassChange diff(ClassInfo before, ClassInfo after) {
        ClassChange change = new ClassChange();
        int classDelta = before.access ^ after.access;
        if ((classDelta & VISIBILITY_MASK) != 0 || (classDelta & Opcodes.ACC_FINAL) != 0) {
            change.classChanged = true;
            change.classAccess = after.access;
            change.classVisibilityChanged = (classDelta & VISIBILITY_MASK) != 0;
            change.classFinalChanged = (classDelta & Opcodes.ACC_FINAL) != 0;
        }

        for (Map.Entry<String, Integer> field : before.fields.entrySet()) {
            Integer newAccess = after.fields.get(field.getKey());
            if (newAccess == null)
                continue;
            int delta = field.getValue() ^ newAccess;
            boolean visibility = (delta & VISIBILITY_MASK) != 0;
            boolean fin = (delta & Opcodes.ACC_FINAL) != 0;
            if (visibility || fin)
                change.fields.put(field.getKey(),
                        new MemberChange(newAccess, visibility, fin));
        }

        Map<String, Integer> methodCounts = null;
        Map<String, Integer> simpleCounts = null;
        for (Map.Entry<String, Integer> method : before.methods.entrySet()) {
            Integer newAccess = after.methods.get(method.getKey());
            if (newAccess == null)
                continue;
            int delta = method.getValue() ^ newAccess;
            boolean visibility = (delta & VISIBILITY_MASK) != 0;
            boolean fin = (delta & Opcodes.ACC_FINAL) != 0;
            if (visibility || fin) {
                // Most classes have no changed methods; don't build overload indexes for them.
                if (methodCounts == null) {
                    methodCounts = new HashMap<>();
                    simpleCounts = new HashMap<>();
                    for (String signature : before.methods.keySet()) {
                        int paren = signature.indexOf('(');
                        String name = signature.substring(0, paren);
                        Type[] args = Type.getArgumentTypes(signature.substring(paren));
                        methodCounts.merge(methodKey(name, args.length), 1, Integer::sum);
                        simpleCounts.merge(methodKey(name, args, true), 1, Integer::sum);
                    }
                }
                int paren = method.getKey().indexOf('(');
                String name = method.getKey().substring(0, paren);
                Type[] args = Type.getArgumentTypes(method.getKey().substring(paren));
                MemberChange member = new MemberChange(newAccess, visibility, fin);
                change.methods.put(methodKey(name, args, false), member);
                String simple = methodKey(name, args, true);
                if (simpleCounts.get(simple) == 1) change.methods.put(simple, member);
                String arity = methodKey(name, args.length);
                if (methodCounts.get(arity) == 1) change.methods.put(arity, member);
            }
        }

        return change;
    }

    private static String applyChanges(Task task, String source, String sourceClass, Map<String, ClassChange> changes,
                                URLClassLoader jdtLoader) {
        Map<String, Object[]> targets = new HashMap<>();
        for (Map.Entry<String, ClassChange> entry : changes.entrySet()) {
            String owner = entry.getKey();
            if (!owner.equals(sourceClass) && !owner.startsWith(sourceClass + "$"))
                continue;

            String suffix = owner.substring(sourceClass.length());
            int nesting = suffix.isEmpty() ? 0 : suffix.split("\\$", -1).length - 1;
            int separator = Math.max(owner.lastIndexOf('.'), owner.lastIndexOf('$'));
            String simpleName = owner.substring(separator + 1);
            ClassChange change = entry.getValue();
            targets.put(nesting + ":" + simpleName, new Object[] {
                    change.classChanged ? change.classAccess : -1,
                    change.classVisibilityChanged,
                    change.classFinalChanged,
                    toMemberSpec(change.fields),
                    toMemberSpec(change.methods)
            });
        }
        if (targets.isEmpty())
            return source;
        if (jdtLoader == null) {
            task.getLogger().warn("JDT rewriter unavailable, leaving {} unchanged", sourceClass);
            return source;
        }

        try {
            Class<?> helper = jdtLoader.loadClass(HELPER_CLASS);
            Object result = helper.getMethod("rewrite", String.class, Map.class).invoke(null, source, targets);
            Object diagnostics = helper.getMethod("getLastDiagnostics").invoke(null);
            if (diagnostics instanceof String && !((String) diagnostics).isEmpty())
                task.getLogger().warn("{}", diagnostics);
            return (String) result;
        } catch (Exception e) {
            task.getLogger().warn("JDT rewrite failed for {}: {}", sourceClass, e.toString());
            return source;
        }
    }

    private static Map<String, Object[]> toMemberSpec(Map<String, MemberChange> members) {
        Map<String, Object[]> result = new HashMap<>();
        for (Map.Entry<String, MemberChange> entry : members.entrySet()) {
            MemberChange member = entry.getValue();
            result.put(entry.getKey(), new Object[] {
                    member.access, member.visibilityChanged, member.finalChanged
            });
        }
        return result;
    }

    private static URLClassLoader createJdtLoader(Task task) {
        try {
            Set<URL> sourceUrls = new LinkedHashSet<>();
            ClassLoader classLoader = ApplyAccessTransformersToSourcesTask.class.getClassLoader();
            while (classLoader != null) {
                if (classLoader instanceof URLClassLoader) {
                    for (URL url : ((URLClassLoader) classLoader).getURLs()) {
                        if (isJdtUrl(url))
                            sourceUrls.add(url);
                    }
                }
                classLoader = classLoader.getParent();
            }
            if (sourceUrls.isEmpty()) {
                task.getLogger().warn("Could not locate JDT jars on the buildscript classpath");
                return null;
            }

            File unsignedDir = unsignedCopies(task, sourceUrls);
            List<URL> urls = new ArrayList<>();
            File[] jars = unsignedDir.listFiles((dir, name) -> name.endsWith(".jar"));
            if (jars == null || jars.length == 0) {
                task.getLogger().warn("Could not prepare unsigned JDT jars in {}", unsignedDir);
                return null;
            }
            for (File jar : jars)
                urls.add(jar.toURI().toURL());

            ClassLoader parent;
            try {
                parent = (ClassLoader) ClassLoader.class.getMethod("getPlatformClassLoader").invoke(null);
            } catch (Exception e) {
                parent = null;
            }
            return new URLClassLoader(urls.toArray(new URL[0]), parent);
        } catch (Exception e) {
            task.getLogger().warn("Could not create isolated JDT classloader: {}", e.toString());
            return null;
        }
    }

    private static boolean isJdtUrl(URL url) {
        if (!"file".equals(url.getProtocol()))
            return false;
        try {
            File file = new File(url.toURI());
            if (!file.isFile() || !file.getName().endsWith(".jar"))
                return false;
            try (ZipFile zip = new ZipFile(file)) {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    String name = entries.nextElement().getName();
                    if (name.startsWith("org/eclipse/jdt/")
                            || name.startsWith("org/eclipse/core/")
                            || name.startsWith("org/eclipse/text/")
                            || name.startsWith("org/eclipse/equinox/")
                            || name.startsWith("org/eclipse/osgi/")
                            || (HELPER_CLASS.replace('.', '/') + ".class").equals(name))
                        return true;
                }
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    private static File unsignedCopies(Task task, Set<URL> urls)
            throws IOException, NoSuchAlgorithmException, java.net.URISyntaxException {
        List<File> files = new ArrayList<>();
        StringBuilder keySource = new StringBuilder();
        for (URL url : urls) {
            File file = new File(url.toURI());
            files.add(file);
            keySource.append(file.getAbsolutePath()).append(':').append(file.lastModified()).append('\n');
        }
        String key = sha256(keySource.toString());
        File dir = new File(task.getProject().getGradle().getGradleUserHomeDir(),
                "caches/forgegradle/jdt-unsigned/" + key);
        if (!dir.isDirectory()) {
            if (!dir.mkdirs())
                throw new IOException("Could not create " + dir);
            for (File file : files)
                stripSignatures(file, new File(dir, file.getName()));
        }
        return dir;
    }

    private static boolean isSignature(String name) {
        return name.startsWith("META-INF/") && (name.endsWith(".SF") || name.endsWith(".RSA")
                || name.endsWith(".DSA") || name.startsWith("META-INF/SIG-"));
    }

    private static void stripSignatures(File source, File target) throws IOException {
        try (ZipFile zip = new ZipFile(source)) {
            // The bundled Eclipse classes are already unsigned. A direct copy avoids
            // decompressing and recompressing the whole plugin on first AT use.
            if (zip.stream().noneMatch(entry -> isSignature(entry.getName()))) {
                Files.copy(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
                return;
            }
            try (ZipOutputStream output = new ZipOutputStream(new FileOutputStream(target))) {
                byte[] buffer = new byte[32768];
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    String name = entry.getName();
                    if (isSignature(name))
                        continue;
                    output.putNextEntry(new ZipEntry(name));
                    try (InputStream input = zip.getInputStream(entry)) {
                        int read;
                        while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
                    }
                    output.closeEntry();
                }
            }
        }
    }

    private static String sha256(String text) throws NoSuchAlgorithmException {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        StringBuilder result = new StringBuilder();
        for (byte value : digest)
            result.append(String.format("%02x", value));
        return result.toString();
    }

    private static String methodKey(String name, int argCount) {
        return name + "(" + argCount + ")";
    }

    private static String methodKey(String name, Type[] args, boolean simple) {
        StringBuilder key = new StringBuilder(name).append('[');
        for (Type arg : args) {
            String type = arg.getClassName().replace('$', '.');
            if (simple) type = type.substring(type.lastIndexOf('.') + 1);
            key.append(type).append(';');
        }
        return key.append(']').toString();
    }

    private static byte[] readClassEntry(ZipFile zip, ZipEntry entry) throws IOException {
        long size = entry.getSize();
        if (size >= 0 && size <= 1_048_576) {
            byte[] data = new byte[(int) size];
            try (InputStream input = zip.getInputStream(entry)) {
                if (ByteStreams.read(input, data, 0, data.length) == data.length && input.read() == -1)
                    return data;
            }
        }
        // Keep support for unusually large entries and archives with inaccurate sizes.
        return readFully(zip.getInputStream(entry));
    }

    private static byte[] readFully(InputStream stream) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        try (InputStream input = stream) {
            while ((read = input.read(buffer)) != -1) out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    private static final class ClassInfo {
        int access;
        final Map<String, Integer> fields = new HashMap<>();
        final Map<String, Integer> methods = new HashMap<>();
    }

    private static final class ClassChange {
        boolean classChanged;
        boolean classVisibilityChanged;
        boolean classFinalChanged;
        int classAccess;
        final Map<String, MemberChange> fields = new HashMap<>();
        final Map<String, MemberChange> methods = new HashMap<>();

        boolean isEmpty() {
            return !classChanged && fields.isEmpty() && methods.isEmpty();
        }
    }

    private static final class MemberChange {
        final int access;
        final boolean visibilityChanged;
        final boolean finalChanged;

        MemberChange(int access, boolean visibilityChanged, boolean finalChanged) {
            this.access = access;
            this.visibilityChanged = visibilityChanged;
            this.finalChanged = finalChanged;
        }
    }
}
