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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

import org.apache.commons.io.FileUtils;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import io.github.nbauma109.decompiler.search.BytecodeSearchEntry.Access;
import io.github.nbauma109.decompiler.search.BytecodeSearchEntry.Kind;
import io.github.nbauma109.decompiler.testutil.DecompilerTestSupport;

@SuppressWarnings("restriction")
public class BytecodeControlFlowTest {

    private static final String CLASS_NAME = "coverage/flow/FlowFixture";
    private static final String CLEANUP = "cleanup";
    private static final String COUNT = "count";

    private static File directory;
    private static IProject project;
    private static BytecodeSearchIndex.JarIndex index;

    @BeforeClass
    public static void setUp() throws Exception {
        directory = DecompilerTestSupport.createTargetTempDir("bytecode-flow");
        File source = new File(directory, "FlowFixture.java");
        Files.writeString(source.toPath(), """
                package coverage.flow;
                public class FlowFixture {
                    static int count;
                    static long wide;
                    int instance;
                    static void cleanup() {}
                    static void consume(int value) {}
                    static void finallyCleanup() {
                        try {
                            consume(1);
                        } finally {
                            cleanup();
                            count++;
                        }
                    }
                    static void synchronizedCleanup(Object lock) {
                        synchronized (lock) {
                            cleanup();
                        }
                        cleanup();
                    }
                    static void compound(long value) {
                        wide += value;
                    }
                    static void separate(int value) {
                        int old = count;
                        consume(old);
                        count = value;
                    }
                    static void branch(int value) {
                        if (count == value) {
                            count = value + 1;
                        }
                    }
                    static void arrays(int size) {
                        String[][] values = new String[size][2];
                        consume(values.length);
                    }
                    static void dense(int value) {
                        switch (value) {
                            case 0: cleanup(); break;
                            case 1: cleanup(); break;
                            case 2: cleanup(); break;
                            default: break;
                        }
                    }
                    void compoundInstance(int value) {
                        instance += value;
                    }
                    static void consumedRead() {
                        consume(count);
                        count = 1;
                    }
                    static Runnable lambdaBody() {
                        return () -> { cleanup(); consume(count); };
                    }
                    static Runnable methodReference() {
                        return FlowFixture::cleanup;
                    }
                    static java.util.function.Supplier<FlowFixture> constructorReference() {
                        return FlowFixture::new;
                    }
                    static void checkedCatch() {
                        try {
                            throw new java.io.IOException();
                        } catch (java.io.IOException failure) {
                            consume(1);
                        }
                    }
                    static <T extends Number> java.util.List<? extends T> generic(java.util.List<? super T> values) {
                        java.util.List<T> result = new java.util.ArrayList<>();
                        return result;
                    }
                    static void sparse(int value) {
                        switch (value) {
                            case 0: cleanup(); break;
                            case 100: cleanup(); break;
                            default: break;
                        }
                    }
                }
                """, StandardCharsets.UTF_8);
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler);
        assertEquals(0, compiler.run(null, null, null, "-g", "-d",
                directory.getAbsolutePath(), source.getAbsolutePath()));
        File jar = new File(directory, "flow.jar");
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(jar.toPath()))) {
            output.putNextEntry(new JarEntry(CLASS_NAME + ".class"));
            Files.copy(new File(directory, CLASS_NAME + ".class").toPath(), output);
            output.closeEntry();
        }
        var setup = DecompilerTestSupport.createJavaProjectWithJar(jar, "coverage-bytecode-flow-project");
        project = setup.project();
        BytecodeJarIndexer.JarWork work = BytecodeJarIndexer.plan(jar);
        index = BytecodeJarIndexer.index(setup.jarRoot(), jar, work, null, null, new NullProgressMonitor());
        assertNotNull(index);
        assertTrue(index.entryCount() > 0);
    }

    @AfterClass
    public static void tearDown() throws Exception {
        try {
            if (index != null) {
                index.close();
            }
            if (project != null && project.exists()) {
                project.delete(true, true, new NullProgressMonitor());
            }
        } finally {
            FileUtils.deleteQuietly(directory);
        }
    }

    @Test
    public void finallyCleanupCountsSourceCallOnce() throws Exception {
        assertEquals(1, occurrences(Kind.METHOD, CLEANUP, "finallyCleanup", Access.NONE));
        assertEquals(1, occurrences(Kind.METHOD, "consume", "finallyCleanup", Access.NONE));
    }

    @Test
    public void synchronizedCleanupPreservesDistinctCalls() throws Exception {
        assertEquals(2, occurrences(Kind.METHOD, CLEANUP, "synchronizedCleanup", Access.NONE));
    }

    @Test
    public void wideCompoundAssignmentIsOneReadWriteOccurrence() throws Exception {
        assertEquals(1, occurrences(Kind.FIELD, "wide", "compound", Access.READ_WRITE));
        assertEquals(0, occurrences(Kind.FIELD, "wide", "compound", Access.READ));
        assertEquals(0, occurrences(Kind.FIELD, "wide", "compound", Access.WRITE));
    }

    @Test
    public void separatedReadsAndWritesAreNotCollapsed() throws Exception {
        assertEquals(1, occurrences(Kind.FIELD, COUNT, "separate", Access.READ));
        assertEquals(1, occurrences(Kind.FIELD, COUNT, "separate", Access.WRITE));
        assertEquals(0, occurrences(Kind.FIELD, COUNT, "separate", Access.READ_WRITE));
    }

    @Test
    public void conditionalReadAndWriteAreNotCollapsed() throws Exception {
        assertEquals(1, occurrences(Kind.FIELD, COUNT, "branch", Access.READ));
        assertEquals(1, occurrences(Kind.FIELD, COUNT, "branch", Access.WRITE));
        assertEquals(0, occurrences(Kind.FIELD, COUNT, "branch", Access.READ_WRITE));
    }

    @Test
    public void denseAndSparseSwitchesPreserveCalls() throws Exception {
        assertEquals(3, occurrences(Kind.METHOD, CLEANUP, "dense", Access.NONE));
        assertEquals(2, occurrences(Kind.METHOD, CLEANUP, "sparse", Access.NONE));
    }

    @Test
    public void multidimensionalArrayRecordsElementType() throws Exception {
        List<BytecodeSearchEntry> entries = references(Kind.TYPE, "String", "arrays");
        assertTrue(entries.stream().anyMatch(entry -> "java.lang.String".equals(entry.getQualifiedName())));
    }

    @Test
    public void instanceCompoundAssignmentIsOneReadWriteOccurrence() throws Exception {
        assertEquals(1, occurrences(Kind.FIELD, "instance", "compoundInstance", Access.READ_WRITE));
        assertEquals(0, occurrences(Kind.FIELD, "instance", "compoundInstance", Access.READ));
        assertEquals(0, occurrences(Kind.FIELD, "instance", "compoundInstance", Access.WRITE));
    }

    @Test
    public void fieldReadConsumedByMethodCallIsNotCombinedWithLaterWrite() throws Exception {
        assertEquals(1, occurrences(Kind.FIELD, COUNT, "consumedRead", Access.READ));
        assertEquals(1, occurrences(Kind.FIELD, COUNT, "consumedRead", Access.WRITE));
        assertEquals(0, occurrences(Kind.FIELD, COUNT, "consumedRead", Access.READ_WRITE));
    }

    @Test
    public void lambdaReferencesAreAttributedToTheSourceMethod() throws Exception {
        assertEquals(1, occurrences(Kind.METHOD, CLEANUP, "lambdaBody", Access.NONE));
        assertEquals(1, occurrences(Kind.METHOD, "consume", "lambdaBody", Access.NONE));
        assertEquals(1, occurrences(Kind.FIELD, COUNT, "lambdaBody", Access.READ));
    }

    @Test
    public void methodAndConstructorReferencesAreIndexed() throws Exception {
        assertEquals(1, occurrences(Kind.METHOD, CLEANUP, "methodReference", Access.NONE));
        assertEquals(1, occurrences(Kind.CONSTRUCTOR, "FlowFixture", "constructorReference", Access.NONE));
    }

    @Test
    public void exceptionHandlerRecordsTypeAndConstructor() throws Exception {
        assertTrue(references(Kind.TYPE, "IOException", "checkedCatch").stream()
                .anyMatch(entry -> "java.io.IOException".equals(entry.getQualifiedName())));
        assertEquals(1, occurrences(Kind.CONSTRUCTOR, "IOException", "checkedCatch", Access.NONE));
        assertEquals(1, occurrences(Kind.METHOD, "consume", "checkedCatch", Access.NONE));
    }

    @Test
    public void genericSignaturesAndLocalTypesAreIndexed() throws Exception {
        assertTrue(references(Kind.TYPE, "Number", "generic").stream()
                .anyMatch(entry -> "java.lang.Number".equals(entry.getQualifiedName())));
        assertTrue(references(Kind.TYPE, "List", "generic").stream()
                .anyMatch(entry -> "java.util.List".equals(entry.getQualifiedName())));
        assertTrue(references(Kind.TYPE, "ArrayList", "generic").stream()
                .anyMatch(entry -> "java.util.ArrayList".equals(entry.getQualifiedName())));
    }

    private static int occurrences(Kind kind, String name, String method, Access access) throws Exception {
        int count = 0;
        for (BytecodeSearchEntry entry : references(kind, name, method)) {
            if (entry.getAccess() == access) {
                count += entry.getOccurrenceCount();
            }
        }
        return count;
    }

    private static List<BytecodeSearchEntry> references(Kind kind, String name, String method) throws Exception {
        List<BytecodeSearchEntry> entries = new ArrayList<>();
        index.collect(kind, name, name, false, entry -> {
            if (!entry.isDeclaration() && entry.getElement() != null
                    && method.equals(entry.getElement().getElementName())) {
                entries.add(entry);
            }
        });
        return entries;
    }
}
