package dev.gugugaga233.fluxnetworksultimateaddon.patchtool;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Moves only addon classes which are absent from the official Flux Networks
 * JAR into an addon-owned package. References in official patch classes are
 * remapped as well, while official class names remain unchanged.
 */
public final class AddonClassRelocator {
    private static final String SOURCE_PREFIX = "sonar/fluxnetworks/";
    private static final String TARGET_PREFIX =
            "dev/gugugaga233/fluxnetworksultimateaddon/impl/";
    private static final String SERVER_FLUX_NETWORK_ANONYMOUS =
            SOURCE_PREFIX + "common/connection/ServerFluxNetwork$1";
    private static final String GUI_TAB_CREATE_SWITCH =
            SOURCE_PREFIX + "client/gui/tab/GuiTabCreate$1";

    private AddonClassRelocator() {
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 3) {
            throw new IllegalArgumentException(
                    "Usage: AddonClassRelocator <reobfuscated-jar> <output-jar> <official-jar>");
        }

        Path input = Path.of(args[0]);
        Path output = Path.of(args[1]);
        Path official = Path.of(args[2]);
        Set<String> officialClasses = readClassEntries(official);
        Map<String, String> relocation = new HashMap<>();

        try (ZipFile source = new ZipFile(input.toFile())) {
            source.stream()
                    .filter(entry -> !entry.isDirectory() && entry.getName().endsWith(".class"))
                    .map(ZipEntry::getName)
                    .filter(name -> name.startsWith(SOURCE_PREFIX))
                    .filter(name -> !officialClasses.contains(name))
                    .forEach(name -> {
                        String internalName = name.substring(0, name.length() - ".class".length());
                        relocation.put(internalName, TARGET_PREFIX + internalName.substring(SOURCE_PREFIX.length()));
                    });
        }

        Path parent = output.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.deleteIfExists(output);

        SimpleRemapper remapper = new SimpleRemapper(relocation);
        Set<String> emitted = new HashSet<>();
        try (ZipFile source = new ZipFile(input.toFile());
             OutputStream fileOutput = Files.newOutputStream(output);
             ZipOutputStream destination = new ZipOutputStream(fileOutput)) {
            source.stream().filter(entry -> !entry.isDirectory()).forEach(entry -> {
                String outputName = mappedEntryName(entry.getName(), relocation);
                if (!emitted.add(outputName)) {
                    throw new IllegalStateException("Relocation collision at " + outputName);
                }
                try {
                    destination.putNextEntry(new ZipEntry(outputName));
                    try (InputStream inputStream = source.getInputStream(entry)) {
                        if (entry.getName().endsWith(".class")) {
                            ClassReader reader = new ClassReader(inputStream.readAllBytes());
                            ClassWriter writer = new ClassWriter(0);
                            ClassVisitor visitor = new RelocatedClassAccessVisitor(new ClassRemapper(writer, remapper));
                            reader.accept(visitor, 0);
                            destination.write(writer.toByteArray());
                        } else {
                            inputStream.transferTo(destination);
                        }
                    }
                    destination.closeEntry();
                } catch (IOException exception) {
                    throw new RelocationIOException(exception);
                }
            });
        } catch (RelocationIOException exception) {
            throw exception.getCause();
        }

        System.out.println("Relocated " + relocation.size()
                + " addon classes into " + TARGET_PREFIX);
    }

    private static String mappedEntryName(String entryName, Map<String, String> relocation) {
        if (!entryName.endsWith(".class")) {
            return entryName;
        }
        String internalName = entryName.substring(0, entryName.length() - ".class".length());
        String mappedName = relocation.get(internalName);
        return (mappedName == null ? internalName : mappedName) + ".class";
    }

    /**
     * Synthetic classes which are referenced by an official-package patch
     * cross the official/addon JAR boundary. Their class, constructor and
     * synthetic fields must therefore be visible from the transformed
     * official class after relocation.
     */
    private static final class RelocatedClassAccessVisitor extends ClassVisitor {
        private String currentClass;

        private RelocatedClassAccessVisitor(ClassVisitor delegate) {
            super(Opcodes.ASM9, delegate);
        }

        @Override
        public void visit(int version, int access, String name, String signature,
                          String superName, String[] interfaces) {
            currentClass = name;
            if (needsCrossPackageAccess(name)) {
                access = makePublic(access);
            }
            super.visit(version, access, name, signature, superName, interfaces);
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String descriptor,
                                         String signature, String[] exceptions) {
            if (needsCrossPackageAccess(currentClass) && "<init>".equals(name)) {
                access = makePublic(access);
            }
            return super.visitMethod(access, name, descriptor, signature, exceptions);
        }

        @Override
        public FieldVisitor visitField(int access, String name, String descriptor,
                                       String signature, Object value) {
            if (needsCrossPackageAccess(currentClass)) {
                access = makePublic(access);
            }
            return super.visitField(access, name, descriptor, signature, value);
        }

        @Override
        public void visitInnerClass(String name, String outerName, String innerName, int access) {
            if (needsCrossPackageAccess(name)) {
                access = makePublic(access);
            }
            super.visitInnerClass(name, outerName, innerName, access);
        }
    }

    private static boolean needsCrossPackageAccess(String name) {
        return SERVER_FLUX_NETWORK_ANONYMOUS.equals(name)
                || GUI_TAB_CREATE_SWITCH.equals(name);
    }

    private static int makePublic(int access) {
        return (access & ~(Opcodes.ACC_PRIVATE | Opcodes.ACC_PROTECTED)) | Opcodes.ACC_PUBLIC;
    }

    private static Set<String> readClassEntries(Path jar) throws IOException {
        Set<String> result = new HashSet<>();
        try (ZipFile source = new ZipFile(jar.toFile())) {
            source.stream()
                    .filter(entry -> !entry.isDirectory() && entry.getName().endsWith(".class"))
                    .map(entry -> entry.getName().substring(0, entry.getName().length() - ".class".length()))
                    .forEach(name -> result.add(name + ".class"));
        }
        return result;
    }

    private static final class RelocationIOException extends RuntimeException {
        private RelocationIOException(IOException cause) {
            super(cause);
        }

        @Override
        public synchronized IOException getCause() {
            return (IOException) super.getCause();
        }
    }
}
