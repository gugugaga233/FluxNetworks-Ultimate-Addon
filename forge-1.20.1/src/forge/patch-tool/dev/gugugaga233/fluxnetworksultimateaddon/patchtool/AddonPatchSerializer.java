package dev.gugugaga233.fluxnetworksultimateaddon.patchtool;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.InnerClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LineNumberNode;
import org.objectweb.asm.tree.LocalVariableAnnotationNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.MultiANewArrayInsnNode;
import org.objectweb.asm.tree.ParameterNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.TypeAnnotationNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Serializes reobfuscated class nodes into data which Forge's restricted
 * JavaScript coremod environment can rebuild without ClassReader access.
 */
public final class AddonPatchSerializer {
    private AddonPatchSerializer() {
    }

    public static void main(String[] args) throws IOException {
        if (args.length < 3) {
            throw new IllegalArgumentException(
                    "Usage: AddonPatchSerializer <input-jar> <output-json> <class-name>...");
        }

        Path input = Path.of(args[0]);
        Path output = Path.of(args[1]);
        Set<String> targets = new LinkedHashSet<>();
        for (int index = 2; index < args.length; index++) {
            targets.add(args[index]);
        }

        Map<String, Object> root = new LinkedHashMap<>();
        root.put("format", 1);
        Map<String, Object> classes = new LinkedHashMap<>();
        root.put("classes", classes);

        try (ZipFile jar = new ZipFile(input.toFile())) {
            for (String target : targets) {
                String entryName = target.replace('.', '/') + ".class";
                ZipEntry entry = jar.getEntry(entryName);
                if (entry == null) {
                    throw new IllegalStateException("Missing reobfuscated patch class: " + target);
                }

                ClassNode node = new ClassNode();
                try (var stream = jar.getInputStream(entry)) {
                    new ClassReader(stream.readAllBytes()).accept(node, 0);
                }
                classes.put(target, serializeClass(node, target));
            }
        }

        StringBuilder json = new StringBuilder(1_048_576);
        writeJson(root, json);
        Path parent = output.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(output, json, StandardCharsets.UTF_8);
    }

    private static Map<String, Object> serializeClass(ClassNode node, String target) {
        if (node.module != null) {
            throw unsupported(target, "module metadata");
        }
        // Record components are retained from the official ClassNode by the
        // Forge coremod transformer. The payload replaces fields/methods and
        // does not need to reconstruct the Record attribute in JavaScript.
        requireEmpty(node.attrs, target, "class attributes");

        Map<String, Object> result = map();
        result.put("v", node.version);
        result.put("a", node.access);
        result.put("n", node.name);
        result.put("s", node.signature);
        result.put("p", node.superName);
        result.put("i", copy(node.interfaces));
        result.put("oc", node.outerClass);
        result.put("om", node.outerMethod);
        result.put("od", node.outerMethodDesc);
        result.put("va", serializeAnnotations(node.visibleAnnotations, target));
        result.put("ia", serializeAnnotations(node.invisibleAnnotations, target));
        result.put("vta", serializeTypeAnnotations(node.visibleTypeAnnotations, target));
        result.put("ita", serializeTypeAnnotations(node.invisibleTypeAnnotations, target));
        result.put("nh", node.nestHostClass);
        result.put("nm", copy(node.nestMembers));
        result.put("ps", copy(node.permittedSubclasses));
        result.put("ic", serializeInnerClasses(node.innerClasses, target));

        List<Object> fields = new ArrayList<>();
        for (FieldNode field : node.fields) {
            fields.add(serializeField(field, target));
        }
        result.put("f", fields);

        List<Object> methods = new ArrayList<>();
        for (MethodNode method : node.methods) {
            methods.add(serializeMethod(method, target));
        }
        result.put("m", methods);
        return result;
    }

    private static Map<String, Object> serializeField(FieldNode field, String target) {
        requireEmpty(field.attrs, target, "field attributes for " + field.name);
        Map<String, Object> result = map();
        result.put("a", field.access);
        result.put("n", field.name);
        result.put("d", field.desc);
        result.put("s", field.signature);
        result.put("v", field.value == null ? null : serializeConstant(field.value, target));
        result.put("va", serializeAnnotations(field.visibleAnnotations, target));
        result.put("ia", serializeAnnotations(field.invisibleAnnotations, target));
        result.put("vta", serializeTypeAnnotations(field.visibleTypeAnnotations, target));
        result.put("ita", serializeTypeAnnotations(field.invisibleTypeAnnotations, target));
        return result;
    }

    private static Map<String, Object> serializeMethod(MethodNode method, String target) {
        requireEmpty(method.attrs, target, "method attributes for " + method.name + method.desc);
        if (method.annotationDefault != null) {
            throw unsupported(target, "annotation default for " + method.name + method.desc);
        }
        requireEmpty(method.visibleLocalVariableAnnotations, target,
                "visible local variable annotations for " + method.name + method.desc);
        requireEmpty(method.invisibleLocalVariableAnnotations, target,
                "invisible local variable annotations for " + method.name + method.desc);

        Map<String, Object> result = map();
        result.put("a", method.access);
        result.put("n", method.name);
        result.put("d", method.desc);
        result.put("s", method.signature);
        result.put("e", copy(method.exceptions));
        result.put("p", serializeParameters(method.parameters));
        result.put("va", serializeAnnotations(method.visibleAnnotations, target));
        result.put("ia", serializeAnnotations(method.invisibleAnnotations, target));
        result.put("vta", serializeTypeAnnotations(method.visibleTypeAnnotations, target));
        result.put("ita", serializeTypeAnnotations(method.invisibleTypeAnnotations, target));

        IdentityHashMap<LabelNode, Integer> labels = new IdentityHashMap<>();
        List<Object> instructions = new ArrayList<>();
        for (AbstractInsnNode instruction = method.instructions.getFirst(); instruction != null;
             instruction = instruction.getNext()) {
            Map<String, Object> data = serializeInstruction(instruction, labels, target, method);
            if (data != null) {
                instructions.add(data);
            }
        }
        result.put("x", instructions);

        List<Object> tryCatchBlocks = new ArrayList<>();
        for (TryCatchBlockNode block : method.tryCatchBlocks) {
            requireEmpty(block.visibleTypeAnnotations, target,
                    "visible try/catch annotations for " + method.name + method.desc);
            requireEmpty(block.invisibleTypeAnnotations, target,
                    "invisible try/catch annotations for " + method.name + method.desc);
            Map<String, Object> data = map();
            data.put("s", labelId(labels, block.start));
            data.put("e", labelId(labels, block.end));
            data.put("h", labelId(labels, block.handler));
            data.put("t", block.type);
            tryCatchBlocks.add(data);
        }
        result.put("tc", tryCatchBlocks);
        return result;
    }

    private static List<Object> serializeParameters(List<ParameterNode> parameters) {
        List<Object> result = new ArrayList<>();
        if (parameters == null) {
            return result;
        }
        for (ParameterNode parameter : parameters) {
            Map<String, Object> data = map();
            data.put("n", parameter.name);
            data.put("a", parameter.access);
            result.add(data);
        }
        return result;
    }

    private static List<Object> serializeInnerClasses(List<InnerClassNode> innerClasses, String target) {
        List<Object> result = new ArrayList<>();
        if (innerClasses == null) {
            return result;
        }
        for (InnerClassNode innerClass : innerClasses) {
            Map<String, Object> data = map();
            data.put("n", innerClass.name);
            data.put("o", innerClass.outerName);
            data.put("i", innerClass.innerName);
            data.put("a", innerClass.access);
            result.add(data);
        }
        return result;
    }

    private static Map<String, Object> serializeInstruction(
            AbstractInsnNode instruction,
            IdentityHashMap<LabelNode, Integer> labels,
            String target,
            MethodNode owner) {
        requireEmpty(instruction.visibleTypeAnnotations, target,
                "visible instruction annotations for " + owner.name + owner.desc);
        requireEmpty(instruction.invisibleTypeAnnotations, target,
                "invisible instruction annotations for " + owner.name + owner.desc);

        if (instruction instanceof FrameNode || instruction instanceof LineNumberNode) {
            // ModLauncher recomputes stack frames and debug lines do not affect runtime behavior.
            return null;
        }
        if (instruction instanceof InsnNode) {
            return map("o", "i", "a", instruction.getOpcode());
        }
        if (instruction instanceof IntInsnNode node) {
            return map("o", "in", "a", node.getOpcode(), "v", node.operand);
        }
        if (instruction instanceof VarInsnNode node) {
            return map("o", "vr", "a", node.getOpcode(), "v", node.var);
        }
        if (instruction instanceof TypeInsnNode node) {
            return map("o", "ty", "a", node.getOpcode(), "d", node.desc);
        }
        if (instruction instanceof FieldInsnNode node) {
            return map("o", "fd", "a", node.getOpcode(), "p", node.owner, "n", node.name, "d", node.desc);
        }
        if (instruction instanceof MethodInsnNode node) {
            return map("o", "md", "a", node.getOpcode(), "p", node.owner, "n", node.name,
                    "d", node.desc, "i", node.itf);
        }
        if (instruction instanceof InvokeDynamicInsnNode node) {
            List<Object> arguments = new ArrayList<>();
            for (Object argument : node.bsmArgs) {
                arguments.add(serializeBootstrapConstant(argument, target));
            }
            return map("o", "id", "n", node.name, "d", node.desc,
                    "b", serializeHandle(node.bsm), "x", arguments);
        }
        if (instruction instanceof JumpInsnNode node) {
            return map("o", "jp", "a", node.getOpcode(), "l", labelId(labels, node.label));
        }
        if (instruction instanceof LabelNode node) {
            return map("o", "lb", "l", labelId(labels, node));
        }
        if (instruction instanceof LdcInsnNode node) {
            return map("o", "ld", "v", serializeConstant(node.cst, target));
        }
        if (instruction instanceof IincInsnNode node) {
            return map("o", "ii", "v", node.var, "i", node.incr);
        }
        if (instruction instanceof TableSwitchInsnNode node) {
            List<Object> targets = new ArrayList<>();
            for (LabelNode label : node.labels) {
                targets.add(labelId(labels, label));
            }
            return map("o", "ts", "n", node.min, "x", node.max,
                    "d", labelId(labels, node.dflt), "l", targets);
        }
        if (instruction instanceof LookupSwitchInsnNode node) {
            List<Object> targets = new ArrayList<>();
            for (LabelNode label : node.labels) {
                targets.add(labelId(labels, label));
            }
            return map("o", "ls", "d", labelId(labels, node.dflt),
                    "k", copy(node.keys), "l", targets);
        }
        if (instruction instanceof MultiANewArrayInsnNode node) {
            return map("o", "ma", "d", node.desc, "n", node.dims);
        }
        throw unsupported(target, "instruction " + instruction.getClass().getName());
    }

    private static Map<String, Object> serializeConstant(Object value, String target) {
        if (value instanceof Integer integer) {
            return map("k", "i", "v", integer);
        }
        if (value instanceof String string) {
            return map("k", "s", "v", string);
        }
        if (value instanceof Long longValue) {
            return longData("j", longValue);
        }
        if (value instanceof Float floatValue) {
            return map("k", "f", "v", Float.floatToRawIntBits(floatValue));
        }
        if (value instanceof Double doubleValue) {
            return longData("d", Double.doubleToRawLongBits(doubleValue));
        }
        if (value instanceof Type type) {
            return map("k", "t", "d", type.getDescriptor());
        }
        if (value instanceof Handle handle) {
            return serializeHandle(handle);
        }
        if (value instanceof ConstantDynamic) {
            throw unsupported(target, "constant dynamic");
        }
        throw unsupported(target, "constant " + value.getClass().getName());
    }

    private static Map<String, Object> serializeBootstrapConstant(Object value, String target) {
        Map<String, Object> data = serializeConstant(value, target);
        String kind = (String) data.get("k");
        if (!"i".equals(kind) && !"s".equals(kind) && !"t".equals(kind) && !"h".equals(kind)) {
            throw unsupported(target, "bootstrap constant " + kind);
        }
        return data;
    }

    private static Map<String, Object> serializeHandle(Handle handle) {
        return map("k", "h", "t", handle.getTag(), "p", handle.getOwner(),
                "n", handle.getName(), "d", handle.getDesc(), "i", handle.isInterface());
    }

    private static Map<String, Object> longData(String kind, long value) {
        return map("k", kind, "h", (int) (value >>> 32), "l", (int) value);
    }

    private static List<Object> serializeAnnotations(List<? extends AnnotationNode> annotations, String target) {
        List<Object> result = new ArrayList<>();
        if (annotations == null) {
            return result;
        }
        for (AnnotationNode annotation : annotations) {
            result.add(serializeAnnotation(annotation, target));
        }
        return result;
    }

    private static List<Object> serializeTypeAnnotations(List<TypeAnnotationNode> annotations, String target) {
        List<Object> result = new ArrayList<>();
        if (annotations == null) {
            return result;
        }
        for (TypeAnnotationNode annotation : annotations) {
            Map<String, Object> data = serializeAnnotation(annotation, target);
            data.put("r", annotation.typeRef);
            data.put("p", annotation.typePath == null ? null : annotation.typePath.toString());
            result.add(data);
        }
        return result;
    }

    private static Map<String, Object> serializeAnnotation(AnnotationNode annotation, String target) {
        Map<String, Object> result = map();
        result.put("d", annotation.desc);
        List<Object> values = new ArrayList<>();
        if (annotation.values != null) {
            if ((annotation.values.size() & 1) != 0) {
                throw unsupported(target, "malformed annotation " + annotation.desc);
            }
            for (int index = 0; index < annotation.values.size(); index += 2) {
                List<Object> pair = new ArrayList<>(2);
                pair.add(annotation.values.get(index));
                pair.add(serializeAnnotationValue(annotation.values.get(index + 1), target));
                values.add(pair);
            }
        }
        result.put("v", values);
        return result;
    }

    private static Map<String, Object> serializeAnnotationValue(Object value, String target) {
        if (value instanceof String string) {
            return map("k", "s", "v", string);
        }
        if (value instanceof Integer integer) {
            return map("k", "i", "v", integer);
        }
        if (value instanceof Byte byteValue) {
            return map("k", "i", "v", byteValue.intValue());
        }
        if (value instanceof Short shortValue) {
            return map("k", "i", "v", shortValue.intValue());
        }
        if (value instanceof Character character) {
            return map("k", "i", "v", (int) character.charValue());
        }
        if (value instanceof Boolean bool) {
            return map("k", "z", "v", bool);
        }
        if (value instanceof Type type) {
            return map("k", "t", "d", type.getDescriptor());
        }
        if (value instanceof String[] enumValue && enumValue.length == 2) {
            return map("k", "e", "d", enumValue[0], "v", enumValue[1]);
        }
        if (value instanceof AnnotationNode annotation) {
            return map("k", "a", "v", serializeAnnotation(annotation, target));
        }
        if (value instanceof List<?> values) {
            List<Object> serialized = new ArrayList<>();
            for (Object child : values) {
                serialized.add(serializeAnnotationValue(child, target));
            }
            return map("k", "r", "v", serialized);
        }
        if (value instanceof Long || value instanceof Float || value instanceof Double) {
            throw unsupported(target, "wide annotation value " + value);
        }
        throw unsupported(target, "annotation value " + value.getClass().getName());
    }

    private static int labelId(IdentityHashMap<LabelNode, Integer> labels, LabelNode label) {
        if (label == null) {
            throw new IllegalStateException("Unexpected null label");
        }
        Integer existing = labels.get(label);
        if (existing != null) {
            return existing;
        }
        int next = labels.size();
        labels.put(label, next);
        return next;
    }

    private static List<Object> copy(Collection<?> values) {
        List<Object> result = new ArrayList<>();
        if (values != null) {
            result.addAll(values);
        }
        return result;
    }

    private static void requireEmpty(Collection<?> values, String target, String subject) {
        if (values != null && !values.isEmpty()) {
            throw unsupported(target, subject);
        }
    }

    private static IllegalStateException unsupported(String target, String subject) {
        return new IllegalStateException("Unsupported coremod payload feature in " + target + ": " + subject);
    }

    private static Map<String, Object> map(Object... values) {
        if ((values.length & 1) != 0) {
            throw new IllegalArgumentException("Map entries must be key/value pairs");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        for (int index = 0; index < values.length; index += 2) {
            result.put((String) values[index], values[index + 1]);
        }
        return result;
    }

    private static void writeJson(Object value, StringBuilder output) {
        if (value == null) {
            output.append("null");
            return;
        }
        if (value instanceof String string) {
            writeString(string, output);
            return;
        }
        if (value instanceof Number || value instanceof Boolean) {
            output.append(value);
            return;
        }
        if (value instanceof Map<?, ?> map) {
            output.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (!first) {
                    output.append(',');
                }
                first = false;
                writeString((String) entry.getKey(), output);
                output.append(':');
                writeJson(entry.getValue(), output);
            }
            output.append('}');
            return;
        }
        if (value instanceof Collection<?> collection) {
            output.append('[');
            boolean first = true;
            for (Object element : collection) {
                if (!first) {
                    output.append(',');
                }
                first = false;
                writeJson(element, output);
            }
            output.append(']');
            return;
        }
        throw new IllegalArgumentException("Unsupported JSON value: " + value.getClass().getName());
    }

    private static void writeString(String value, StringBuilder output) {
        output.append('"');
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            switch (character) {
                case '"' -> output.append("\\\"");
                case '\\' -> output.append("\\\\");
                case '\b' -> output.append("\\b");
                case '\f' -> output.append("\\f");
                case '\n' -> output.append("\\n");
                case '\r' -> output.append("\\r");
                case '\t' -> output.append("\\t");
                default -> {
                    if (character < 0x20 || character > 0x7E) {
                        output.append("\\u");
                        String hex = Integer.toHexString(character);
                        for (int pad = hex.length(); pad < 4; pad++) {
                            output.append('0');
                        }
                        output.append(hex);
                    } else {
                        output.append(character);
                    }
                }
            }
        }
        output.append('"');
    }
}
