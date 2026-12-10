package dev.gugugaga233.fluxnetworksultimateaddon.patchtool;

import org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory;
import org.openjdk.nashorn.api.scripting.ClassFilter;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

import javax.script.Invocable;
import javax.script.ScriptEngine;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Executes the coremod script under Forge's real class whitelist and checks
 * that every serialized replacement can be emitted as a valid class file.
 */
public final class CoremodPayloadVerifier {
    private static final Set<String> ALLOWED_PACKAGES = Set.of(
            "java.util",
            "java.util.function",
            "org.objectweb.asm.util"
    );

    private static final Set<String> ALLOWED_CLASSES = Set.of(
            "net.minecraftforge.coremod.api.ASMAPI",
            "org.objectweb.asm.Opcodes",
            "org.objectweb.asm.tree.AbstractInsnNode",
            "org.objectweb.asm.tree.FieldInsnNode",
            "org.objectweb.asm.tree.FrameNode",
            "org.objectweb.asm.tree.IincInsnNode",
            "org.objectweb.asm.tree.InnerClassNode",
            "org.objectweb.asm.tree.InsnNode",
            "org.objectweb.asm.tree.IntInsnNode",
            "org.objectweb.asm.tree.InsnList",
            "org.objectweb.asm.tree.InvokeDynamicInsnNode",
            "org.objectweb.asm.tree.JumpInsnNode",
            "org.objectweb.asm.tree.LabelNode",
            "org.objectweb.asm.tree.LdcInsnNode",
            "org.objectweb.asm.tree.LineNumberNode",
            "org.objectweb.asm.tree.LocalVariableAnnotationNode",
            "org.objectweb.asm.tree.LocalVariableNode",
            "org.objectweb.asm.tree.LookupSwitchInsnNode",
            "org.objectweb.asm.tree.MethodInsnNode",
            "org.objectweb.asm.tree.MultiANewArrayInsnNode",
            "org.objectweb.asm.tree.TableSwitchInsnNode",
            "org.objectweb.asm.tree.TryCatchBlockNode",
            "org.objectweb.asm.tree.TypeAnnotationNode",
            "org.objectweb.asm.tree.TypeInsnNode",
            "org.objectweb.asm.tree.VarInsnNode",
            "org.objectweb.asm.tree.FieldNode",
            "org.objectweb.asm.tree.MethodNode",
            "org.objectweb.asm.tree.ParameterNode",
            "org.objectweb.asm.Attribute",
            "org.objectweb.asm.Handle",
            "org.objectweb.asm.Label",
            "org.objectweb.asm.Type",
            "org.objectweb.asm.TypePath",
            "org.objectweb.asm.TypeReference"
    );

    private CoremodPayloadVerifier() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 4) {
            throw new IllegalArgumentException(
                    "Usage: CoremodPayloadVerifier <official-jar> <payload-json> <coremod-js> <class-name>...");
        }

        Path officialJar = Path.of(args[0]);
        String payload = Files.readString(Path.of(args[1]), StandardCharsets.UTF_8);
        String script = Files.readString(Path.of(args[2]), StandardCharsets.UTF_8);
        script = script.replaceFirst(
                "^var ASMAPI = Java\\.type\\('net\\.minecraftforge\\.coremod\\.api\\.ASMAPI'\\);\\R",
                "");
        if (script.startsWith("var ASMAPI =")) {
            throw new IllegalStateException("Could not replace the ASMAPI bootstrap in the coremod script");
        }

        ClassFilter filter = CoremodPayloadVerifier::isAllowedClass;
        ScriptEngine engine = new NashornScriptEngineFactory().getScriptEngine(filter);
        engine.eval("var __payload = " + payload + ";");
        engine.eval("var ASMAPI = { loadData: function(path) { return __payload; } };\n" + script);

        Object transformers = ((Invocable) engine).invokeFunction("initializeCoreMod");
        if (!(transformers instanceof Map<?, ?> transformerMap)) {
            throw new IllegalStateException("Coremod did not return a transformer map");
        }
        if (transformerMap.size() != args.length - 3) {
            throw new IllegalStateException("Coremod registered " + transformerMap.size()
                    + " transformers for " + (args.length - 3) + " payload classes");
        }

        Invocable invocable = (Invocable) engine;
        int verified = 0;
        try (ZipFile jar = new ZipFile(officialJar.toFile())) {
            for (int index = 3; index < args.length; index++) {
                String className = args[index];
                ClassNode original = readClass(jar, className);
                Object patch = engine.eval("__payload.classes['" + className.replace("'", "\\'") + "']");
                if (patch == null) {
                    throw new IllegalStateException("Missing patch payload for " + className);
                }

                Object transformed = invocable.invokeFunction("applyPatch", original, patch);
                if (!(transformed instanceof ClassNode node)) {
                    throw new IllegalStateException("Coremod returned a non-class node for " + className);
                }
                String expectedName = className.replace('.', '/');
                if (!expectedName.equals(node.name)) {
                    throw new IllegalStateException("Coremod changed class name from " + expectedName + " to " + node.name);
                }

                ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
                node.accept(writer);
                byte[] rebuilt = writer.toByteArray();
                ClassNode parsed = new ClassNode();
                new ClassReader(rebuilt).accept(parsed, 0);
                validateStructure(node, parsed, className);
                verified++;
            }
        }

        System.out.println("Verified " + verified + " Forge coremod class replacements");
    }

    private static ClassNode readClass(ZipFile jar, String className) throws IOException {
        String entryName = className.replace('.', '/') + ".class";
        ZipEntry entry = jar.getEntry(entryName);
        if (entry == null) {
            throw new IllegalStateException("Official Flux Networks JAR is missing " + className);
        }
        ClassNode node = new ClassNode();
        try (var stream = jar.getInputStream(entry)) {
            new ClassReader(stream.readAllBytes()).accept(node, 0);
        }
        return node;
    }

    private static void validateStructure(ClassNode expected, ClassNode actual, String className) {
        if (expected.access != actual.access || !expected.name.equals(actual.name)
                || !equalsNullable(expected.signature, actual.signature)
                || !equalsNullable(expected.superName, actual.superName)
                || !expected.interfaces.equals(actual.interfaces)) {
            throw new IllegalStateException("Class header changed while rebuilding " + className);
        }
        if (expected.fields.size() != actual.fields.size()) {
            throw new IllegalStateException("Field count changed while rebuilding " + className);
        }
        if (expected.methods.size() != actual.methods.size()) {
            throw new IllegalStateException("Method count changed while rebuilding " + className);
        }
        for (int index = 0; index < expected.fields.size(); index++) {
            FieldNode before = expected.fields.get(index);
            FieldNode after = actual.fields.get(index);
            if (before.access != after.access || !before.name.equals(after.name)
                    || !before.desc.equals(after.desc) || !equalsNullable(before.signature, after.signature)) {
                throw new IllegalStateException("Field layout changed while rebuilding " + className + ": " + before.name);
            }
        }
        for (int index = 0; index < expected.methods.size(); index++) {
            MethodNode before = expected.methods.get(index);
            MethodNode after = actual.methods.get(index);
            if (before.access != after.access || !before.name.equals(after.name)
                    || !before.desc.equals(after.desc) || !equalsNullable(before.signature, after.signature)) {
                throw new IllegalStateException("Method layout changed while rebuilding " + className
                        + ": " + before.name + before.desc);
            }
        }
    }

    private static boolean equalsNullable(Object first, Object second) {
        return first == null ? second == null : first.equals(second);
    }

    private static boolean isAllowedClass(String name) {
        if (ALLOWED_CLASSES.contains(name)) {
            return true;
        }
        int separator = name.lastIndexOf('.');
        return separator >= 0 && ALLOWED_PACKAGES.contains(name.substring(0, separator));
    }
}
