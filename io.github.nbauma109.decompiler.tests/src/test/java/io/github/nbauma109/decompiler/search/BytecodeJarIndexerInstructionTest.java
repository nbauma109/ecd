/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.search;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Collectors;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.junit.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import io.github.nbauma109.decompiler.testutil.DecompilerTestSupport;
import io.github.nbauma109.decompiler.testutil.DecompilerTestSupport.BundleJarProjectSetup;

/**
 * Indexes hand-written class files, so that the handling of each instruction and declaration does not depend
 * on which libraries of the workspace happen to be indexed in the background while the tests run.
 */
@SuppressWarnings("restriction")
public class BytecodeJarIndexerInstructionTest {

    private static final String SUBJECT = "pkg/Subject"; //$NON-NLS-1$
    private static final String HOLDER = "pkg/Holder"; //$NON-NLS-1$
    private static final String OBJECT = "java/lang/Object"; //$NON-NLS-1$

    @Test
    public void compoundInstanceFieldAccessesAreCollapsedOnlyWithTheirOwnWrite() throws Exception {
        ClassWriter writer = newClass(SUBJECT, OBJECT);
        MethodVisitor update = startMethod(writer, Opcodes.ACC_STATIC, "update", "(Lpkg/Holder;Lpkg/Holder;)V"); //$NON-NLS-1$ //$NON-NLS-2$
        // first.total += second.operand
        update.visitVarInsn(Opcodes.ALOAD, 0);
        update.visitInsn(Opcodes.DUP);
        field(update, Opcodes.GETFIELD, "total", "I"); //$NON-NLS-1$ //$NON-NLS-2$
        update.visitVarInsn(Opcodes.ALOAD, 1);
        field(update, Opcodes.GETFIELD, "operand", "I"); //$NON-NLS-1$ //$NON-NLS-2$
        update.visitInsn(Opcodes.IADD);
        field(update, Opcodes.PUTFIELD, "total", "I"); //$NON-NLS-1$ //$NON-NLS-2$
        // a duplicated read which is followed by the write of another field
        update.visitVarInsn(Opcodes.ALOAD, 0);
        update.visitInsn(Opcodes.DUP);
        field(update, Opcodes.GETFIELD, "source", "I"); //$NON-NLS-1$ //$NON-NLS-2$
        field(update, Opcodes.PUTFIELD, "target", "I"); //$NON-NLS-1$ //$NON-NLS-2$
        endMethod(update);
        // a duplicated read which is followed by no write at all
        MethodVisitor read = startMethod(writer, Opcodes.ACC_STATIC, "read", "(Lpkg/Holder;)V"); //$NON-NLS-1$ //$NON-NLS-2$
        read.visitVarInsn(Opcodes.ALOAD, 0);
        read.visitInsn(Opcodes.DUP);
        field(read, Opcodes.GETFIELD, "unwritten", "I"); //$NON-NLS-1$ //$NON-NLS-2$
        field(read, Opcodes.GETFIELD, "next", "I"); //$NON-NLS-1$ //$NON-NLS-2$
        endMethod(read);

        List<BytecodeSearchEntry> entries = index(Map.of(SUBJECT, finish(writer)));

        assertEquals(List.of("READ_WRITE"), accesses(entries, "total")); //$NON-NLS-1$ //$NON-NLS-2$
        assertEquals(List.of("READ"), accesses(entries, "operand")); //$NON-NLS-1$ //$NON-NLS-2$
        assertEquals(List.of("READ"), accesses(entries, "source")); //$NON-NLS-1$ //$NON-NLS-2$
        assertEquals(List.of("WRITE"), accesses(entries, "target")); //$NON-NLS-1$ //$NON-NLS-2$
        assertEquals(List.of("READ"), accesses(entries, "unwritten")); //$NON-NLS-1$ //$NON-NLS-2$
        assertEquals(List.of("READ"), accesses(entries, "next")); //$NON-NLS-1$ //$NON-NLS-2$
    }

    @Test
    public void compoundStaticFieldAccessesFollowTheDepthOfTheStack() throws Exception {
        ClassWriter writer = newClass(SUBJECT, OBJECT);
        MethodVisitor update = startMethod(writer, Opcodes.ACC_STATIC, "update", "(Lpkg/Holder;)V"); //$NON-NLS-1$ //$NON-NLS-2$
        // Holder.kept += Math.abs(1000): the call leaves the read value on the stack
        field(update, Opcodes.GETSTATIC, "kept", "I"); //$NON-NLS-1$ //$NON-NLS-2$
        update.visitIntInsn(Opcodes.SIPUSH, 1000);
        abs(update);
        update.visitInsn(Opcodes.IADD);
        field(update, Opcodes.PUTSTATIC, "kept", "I"); //$NON-NLS-1$ //$NON-NLS-2$
        // Holder.consumed = Math.abs(Holder.consumed): the call takes it, so this is no compound assignment
        field(update, Opcodes.GETSTATIC, "consumed", "I"); //$NON-NLS-1$ //$NON-NLS-2$
        abs(update);
        field(update, Opcodes.PUTSTATIC, "consumed", "I"); //$NON-NLS-1$ //$NON-NLS-2$
        // Holder.wide += 1L
        field(update, Opcodes.GETSTATIC, "wide", "J"); //$NON-NLS-1$ //$NON-NLS-2$
        update.visitInsn(Opcodes.LCONST_1);
        update.visitInsn(Opcodes.LADD);
        update.visitInsn(Opcodes.DUP2);
        update.visitInsn(Opcodes.POP2);
        field(update, Opcodes.PUTSTATIC, "wide", "J"); //$NON-NLS-1$ //$NON-NLS-2$
        // a store which comes after the read of another field
        field(update, Opcodes.GETSTATIC, "pending", "I"); //$NON-NLS-1$ //$NON-NLS-2$
        update.visitVarInsn(Opcodes.ALOAD, 0);
        field(update, Opcodes.GETFIELD, "between", "I"); //$NON-NLS-1$ //$NON-NLS-2$
        update.visitVarInsn(Opcodes.ISTORE, 1);
        field(update, Opcodes.PUTSTATIC, "pending", "I"); //$NON-NLS-1$ //$NON-NLS-2$
        update.visitIincInsn(1, 1);
        update.visitIntInsn(Opcodes.BIPUSH, 10);
        update.visitIntInsn(Opcodes.NEWARRAY, Opcodes.T_INT);
        update.visitInsn(Opcodes.POP);
        update.visitInsn(Opcodes.ACONST_NULL);
        update.visitInsn(Opcodes.POP);
        endMethod(update);

        List<BytecodeSearchEntry> entries = index(Map.of(SUBJECT, finish(writer)));

        assertEquals(List.of("READ_WRITE"), accesses(entries, "kept")); //$NON-NLS-1$ //$NON-NLS-2$
        assertEquals(List.of("READ", "WRITE"), accesses(entries, "consumed")); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        assertEquals(List.of("READ_WRITE"), accesses(entries, "wide")); //$NON-NLS-1$ //$NON-NLS-2$
        assertEquals(List.of("READ_WRITE"), accesses(entries, "pending")); //$NON-NLS-1$ //$NON-NLS-2$
        assertEquals(List.of("READ"), accesses(entries, "between")); //$NON-NLS-1$ //$NON-NLS-2$
    }

    @Test
    public void declarationAndTypeReferencesCoverArraysNestedTypesAndExceptions() throws Exception {
        // the superclass is named by a signature, which is indexed once the inner classes are known
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, SUBJECT, "Lpkg/Base$Parent;", "pkg/Base$Parent", null); //$NON-NLS-1$ //$NON-NLS-2$
        writer.visitInnerClass("pkg/Base$Parent", "pkg/Base", "Parent", Opcodes.ACC_STATIC); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        writer.visitInnerClass("pkg/Outer$Nested", "pkg/Outer", "Nested", Opcodes.ACC_STATIC); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        MethodVisitor describe = writer.visitMethod(Opcodes.ACC_PUBLIC, "describe", //$NON-NLS-1$
                "([Ljava/lang/String;Ljava/lang/Object;I)V", null, new String[] { "java/io/IOException" }); //$NON-NLS-1$ //$NON-NLS-2$
        describe.visitCode();
        describe.visitTypeInsn(Opcodes.CHECKCAST, "[Lpkg/Element;"); //$NON-NLS-1$
        describe.visitTypeInsn(Opcodes.CHECKCAST, "pkg/Outer$Nested"); //$NON-NLS-1$
        endMethod(describe);
        endMethod(startMethod(writer, Opcodes.ACC_BRIDGE | Opcodes.ACC_SYNTHETIC, "bridged", "()V")); //$NON-NLS-1$ //$NON-NLS-2$
        endMethod(startMethod(writer, Opcodes.ACC_SYNTHETIC, "generated", "()V")); //$NON-NLS-1$ //$NON-NLS-2$

        List<BytecodeSearchEntry> entries = index(Map.of(SUBJECT, finish(writer)));

        assertEquals(1, declarations(entries, "describe").size()); //$NON-NLS-1$
        assertTrue(declarations(entries, "bridged").isEmpty()); //$NON-NLS-1$
        assertTrue(declarations(entries, "generated").isEmpty()); //$NON-NLS-1$
        for (String type : List.of("java.io.IOException", "pkg.Element", "pkg.Outer.Nested", "pkg.Outer", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
                "pkg.Base.Parent", "pkg.Base")) { //$NON-NLS-1$ //$NON-NLS-2$
            assertTrue(type, entries.stream()
                    .anyMatch(entry -> !entry.isDeclaration() && type.equals(entry.getQualifiedName())));
        }
    }

    @Test
    public void innerConstructorWithoutTheOuterParameterKeepsAllItsParameters() throws Exception {
        ClassWriter writer = newClass("pkg/Outer$Inner", OBJECT); //$NON-NLS-1$
        writer.visitInnerClass("pkg/Outer$Inner", "pkg/Outer", "Inner", Opcodes.ACC_PUBLIC); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        endMethod(startMethod(writer, Opcodes.ACC_PUBLIC, "<init>", "()V")); //$NON-NLS-1$ //$NON-NLS-2$
        endMethod(startMethod(writer, Opcodes.ACC_PUBLIC, "<init>", "(Lpkg/Visible;)V")); //$NON-NLS-1$ //$NON-NLS-2$

        MethodVisitor generic = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljava/util/List;)V", //$NON-NLS-1$ //$NON-NLS-2$
                "(Ljava/util/List<Lpkg/Item;>;)V", null); //$NON-NLS-1$
        generic.visitCode();
        endMethod(generic);

        List<BytecodeSearchEntry> entries = index(Map.of("pkg/Outer$Inner", finish(writer))); //$NON-NLS-1$

        assertTrue(entries.stream()
                .anyMatch(entry -> !entry.isDeclaration() && "pkg.Visible".equals(entry.getQualifiedName()))); //$NON-NLS-1$
        assertTrue(entries.stream()
                .anyMatch(entry -> !entry.isDeclaration() && "pkg.Item".equals(entry.getQualifiedName()))); //$NON-NLS-1$
    }

    @Test
    public void callsCopiedFromAFinallyBlockAreCountedOnce() throws Exception {
        ClassWriter writer = newClass(SUBJECT, OBJECT);
        MethodVisitor guarded = startMethod(writer, Opcodes.ACC_STATIC, "guarded", "()V"); //$NON-NLS-1$ //$NON-NLS-2$
        Label start = new Label();
        Label end = new Label();
        Label handler = new Label();
        guarded.visitTryCatchBlock(start, end, handler, null);
        guarded.visitLabel(start);
        guarded.visitLineNumber(3, start);
        guarded.visitInsn(Opcodes.NOP);
        // the copy of the finally block on the normal path
        guarded.visitLabel(end);
        guarded.visitLineNumber(5, end);
        construct(guarded, "pkg/Resource"); //$NON-NLS-1$
        release(guarded);
        guarded.visitInsn(Opcodes.RETURN);
        // the finally block itself, as the handler of any exception
        guarded.visitLabel(handler);
        guarded.visitVarInsn(Opcodes.ASTORE, 0);
        Label inHandler = new Label();
        guarded.visitLabel(inHandler);
        guarded.visitLineNumber(5, inHandler);
        construct(guarded, "pkg/Resource"); //$NON-NLS-1$
        release(guarded);
        guarded.visitVarInsn(Opcodes.ALOAD, 0);
        guarded.visitInsn(Opcodes.ATHROW);
        guarded.visitMaxs(4, 4);
        guarded.visitEnd();

        List<BytecodeSearchEntry> entries = index(Map.of(SUBJECT, finish(writer)));

        assertEquals(List.of(1), occurrences(entries, "CONSTRUCTOR", "Resource")); //$NON-NLS-1$ //$NON-NLS-2$
        assertEquals(List.of(1), occurrences(entries, "METHOD", "release")); //$NON-NLS-1$ //$NON-NLS-2$
    }

    @Test
    public void unreadableClassFileDoesNotStopTheIndexingOfTheOthers() throws Exception {
        ClassWriter writer = newClass(SUBJECT, OBJECT);

        List<BytecodeSearchEntry> entries = index(Map.of(SUBJECT, finish(writer), "pkg/Broken", new byte[4])); //$NON-NLS-1$

        assertEquals(1, declarations(entries, "Subject").size()); //$NON-NLS-1$
        assertTrue(declarations(entries, "Broken").isEmpty()); //$NON-NLS-1$
    }

    // ------------------------------------------------------------------
    // Class file generation
    // ------------------------------------------------------------------

    private static ClassWriter newClass(String name, String superName) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, superName, null);
        return writer;
    }

    private static byte[] finish(ClassWriter writer) {
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static MethodVisitor startMethod(ClassWriter writer, int access, String name, String descriptor) {
        MethodVisitor method = writer.visitMethod(access, name, descriptor, null, null);
        method.visitCode();
        return method;
    }

    private static void endMethod(MethodVisitor method) {
        method.visitInsn(Opcodes.RETURN);
        method.visitMaxs(6, 6);
        method.visitEnd();
    }

    private static void field(MethodVisitor method, int opcode, String name, String descriptor) {
        method.visitFieldInsn(opcode, HOLDER, name, descriptor);
    }

    private static void abs(MethodVisitor method) {
        method.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Math", "abs", "(I)I", false); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
    }

    private static void construct(MethodVisitor method, String type) {
        method.visitTypeInsn(Opcodes.NEW, type);
        method.visitInsn(Opcodes.DUP);
        method.visitMethodInsn(Opcodes.INVOKESPECIAL, type, "<init>", "()V", false); //$NON-NLS-1$ //$NON-NLS-2$
        method.visitInsn(Opcodes.POP);
    }

    private static void release(MethodVisitor method) {
        method.visitMethodInsn(Opcodes.INVOKESTATIC, "pkg/Resource", "release", "()V", false); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
    }

    // ------------------------------------------------------------------
    // Indexing
    // ------------------------------------------------------------------

    private static List<BytecodeSearchEntry> index(Map<String, byte[]> classes) throws Exception {
        File tempDir = DecompilerTestSupport.createTargetTempDir("bytecode-jar-indexer-instructions"); //$NON-NLS-1$
        File jar = new File(tempDir, "instructions.jar"); //$NON-NLS-1$
        BundleJarProjectSetup setup = null;
        try {
            writeJar(jar, classes);
            setup = DecompilerTestSupport.createJavaProjectWithJar(jar, "bytecode-jar-indexer-instruction-project"); //$NON-NLS-1$
            try (Connection connection = openTestDatabase()) {
                BytecodeSearchIndex.JarIndex index = BytecodeJarIndexer.index(setup.jarRoot(), jar,
                        BytecodeJarIndexer.plan(jar), connection, new Object(), new NullProgressMonitor());
                assertNotNull(index);
                return entries(index);
            }
        } finally {
            if (setup != null) {
                setup.project().delete(true, true, new NullProgressMonitor());
            }
            org.apache.commons.io.FileUtils.deleteQuietly(tempDir);
        }
    }

    private static void writeJar(File jar, Map<String, byte[]> classes) throws IOException {
        try (JarOutputStream output = new JarOutputStream(new FileOutputStream(jar))) {
            for (Map.Entry<String, byte[]> entry : classes.entrySet()) {
                output.putNextEntry(new JarEntry(entry.getKey() + ".class")); //$NON-NLS-1$
                output.write(entry.getValue());
                output.closeEntry();
            }
        }
    }

    private static Connection openTestDatabase() throws Exception {
        Class<?> store = Class.forName("io.github.nbauma109.decompiler.search.SqliteEntryStore", true, //$NON-NLS-1$
                BytecodeSearchIndex.class.getClassLoader());
        Method open = store.getDeclaredMethod("openInMemoryDatabase"); //$NON-NLS-1$
        open.setAccessible(true);
        return (Connection) open.invoke(null);
    }

    private static List<BytecodeSearchEntry> entries(BytecodeSearchIndex.JarIndex index) throws Exception {
        ClassLoader loader = BytecodeSearchIndex.class.getClassLoader();
        Class<?> kindClass = Class.forName("io.github.nbauma109.decompiler.search.BytecodeSearchEntry$Kind", true, //$NON-NLS-1$
                loader);
        Class<?> consumerClass = Class.forName("io.github.nbauma109.decompiler.search.EntryStore$EntryConsumer", true, //$NON-NLS-1$
                loader);
        List<BytecodeSearchEntry> result = new ArrayList<>();
        Object consumer = Proxy.newProxyInstance(loader, new Class<?>[] { consumerClass }, (proxy, method, args) -> {
            if ("accept".equals(method.getName())) { //$NON-NLS-1$
                result.add((BytecodeSearchEntry) args[0]);
            }
            return null;
        });
        Method collect = BytecodeSearchIndex.JarIndex.class.getDeclaredMethod("collect", kindClass, String.class, //$NON-NLS-1$
                String.class, boolean.class, consumerClass);
        collect.setAccessible(true);
        for (Object kind : kindClass.getEnumConstants()) {
            collect.invoke(index, kind, null, null, Boolean.TRUE, consumer);
        }
        return result;
    }

    private static List<String> accesses(List<BytecodeSearchEntry> entries, String name) {
        return entries.stream()
                .filter(entry -> !entry.isDeclaration() && name.equals(entry.getName()))
                .map(entry -> entry.getAccess().toString())
                .sorted()
                .collect(Collectors.toList());
    }

    private static List<BytecodeSearchEntry> declarations(List<BytecodeSearchEntry> entries, String name) {
        return entries.stream()
                .filter(entry -> entry.isDeclaration() && name.equals(entry.getName()))
                .toList();
    }

    private static List<Integer> occurrences(List<BytecodeSearchEntry> entries, String kind, String name) {
        return entries.stream()
                .filter(entry -> !entry.isDeclaration() && name.equals(entry.getName()) && kind.equals(kind(entry)))
                .map(BytecodeSearchEntry::getOccurrenceCount)
                .toList();
    }

    private static String kind(BytecodeSearchEntry entry) {
        try {
            Method getKind = BytecodeSearchEntry.class.getDeclaredMethod("getKind"); //$NON-NLS-1$
            getKind.setAccessible(true);
            return getKind.invoke(entry).toString();
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }
}
