/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.search;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IProjectDescription;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.jdt.core.IJavaProject;
import org.eclipse.jdt.core.IPackageFragmentRoot;
import org.eclipse.jdt.core.JavaCore;
import org.junit.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.ModuleVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import io.github.nbauma109.decompiler.testutil.DecompilerTestSupport;

@SuppressWarnings("restriction")
public class BytecodeJarIndexerTest {

    @Test
    public void isGenericSignatureTellsGenericSignaturesFromJvmDescriptors() {
        assertFalse(BytecodeJarIndexer.isGenericSignature("I")); //$NON-NLS-1$
        assertFalse(BytecodeJarIndexer.isGenericSignature("Ljava/lang/Thread;")); //$NON-NLS-1$
        assertFalse(BytecodeJarIndexer.isGenericSignature("[Ljava/util/TreeMap;")); //$NON-NLS-1$
        assertFalse(BytecodeJarIndexer.isGenericSignature("(Ljava/lang/Thread;I[J)Ljava/lang/Throwable;")); //$NON-NLS-1$
        assertFalse(BytecodeJarIndexer.isGenericSignature("(Ljava/lang/String")); //$NON-NLS-1$
        assertFalse(BytecodeJarIndexer.isGenericSignature("()V^TX;")); //$NON-NLS-1$
        assertFalse(BytecodeJarIndexer.isGenericSignature("()V^Ljava/io/IOException;^TE;")); //$NON-NLS-1$

        assertTrue(BytecodeJarIndexer.isGenericSignature("TT;")); //$NON-NLS-1$
        assertTrue(BytecodeJarIndexer.isGenericSignature("(TT;)V")); //$NON-NLS-1$
        assertTrue(BytecodeJarIndexer.isGenericSignature("(Ljava/lang/Thread;)TT;")); //$NON-NLS-1$
        assertTrue(BytecodeJarIndexer.isGenericSignature("[TE;")); //$NON-NLS-1$
        assertTrue(BytecodeJarIndexer.isGenericSignature("Ljava/util/List<Ljava/lang/String;>;")); //$NON-NLS-1$
        assertTrue(BytecodeJarIndexer.isGenericSignature("<T:Ljava/lang/Object;>(TT;)V")); //$NON-NLS-1$
    }

    @Test
    public void planSkipsMultiReleaseVersionedClassEntries()
            throws IOException {
        File tempDir = DecompilerTestSupport.createTargetTempDir("bytecode-jar-indexer"); //$NON-NLS-1$
        File jar = new File(tempDir, "multi-release.jar"); //$NON-NLS-1$
        try {
            createJar(jar);

            BytecodeJarIndexer.JarWork work = BytecodeJarIndexer.plan(jar);

            assertEquals(1, work.entries().size());
            assertEquals("pkg/Base.class", work.entries().get(0).name()); //$NON-NLS-1$
            assertNotNull(work.contentHash());
        } finally {
            org.apache.commons.io.FileUtils.deleteQuietly(tempDir);
        }
    }

    @Test
    public void scanLeavesContentHashForTheCacheFastPath() throws IOException {
        File tempDir = DecompilerTestSupport.createTargetTempDir("bytecode-jar-indexer-scan"); //$NON-NLS-1$
        File jar = new File(tempDir, "scan.jar"); //$NON-NLS-1$
        try {
            createJar(jar);

            BytecodeJarIndexer.JarWork work = BytecodeJarIndexer.scan(jar, null);

            assertNotNull(work);
            assertNull(work.contentHash());
            BytecodeJarIndexer.JarWork hashed = BytecodeJarIndexer.withContentHash(work, jar);
            assertNotNull(hashed);
            assertEquals(work.fileCrc(), hashed.fileCrc());
            assertNotNull(hashed.contentHash());
        } finally {
            org.apache.commons.io.FileUtils.deleteQuietly(tempDir);
        }
    }

    @Test
    public void scanFingerprintChangesWhenAClassIsModifiedWithSameTimestamp() throws IOException {
        File tempDir = DecompilerTestSupport.createTargetTempDir("bytecode-jar-indexer-modified"); //$NON-NLS-1$
        File jar = new File(tempDir, "modified.jar"); //$NON-NLS-1$
        try {
            try (JarOutputStream output = new JarOutputStream(new FileOutputStream(jar))) {
                addClass(output, "pkg/Base.class", emptyClassBytes("pkg/Base")); //$NON-NLS-1$ //$NON-NLS-2$
            }
            long lastModified = jar.lastModified();
            BytecodeJarIndexer.JarWork before = BytecodeJarIndexer.scan(jar, null);

            try (JarOutputStream output = new JarOutputStream(new FileOutputStream(jar))) {
                ClassWriter writer = new ClassWriter(0);
                writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "pkg/Base", null, "java/lang/Object", null); //$NON-NLS-1$ //$NON-NLS-2$
                writer.visitField(Opcodes.ACC_PUBLIC, "value", "I", null, null).visitEnd(); //$NON-NLS-1$ //$NON-NLS-2$
                writer.visitEnd();
                addClass(output, "pkg/Base.class", writer.toByteArray()); //$NON-NLS-1$
            }
            jar.setLastModified(lastModified);

            BytecodeJarIndexer.JarWork after = BytecodeJarIndexer.scan(jar, null);

            assertNotNull(before);
            assertNotNull(after);
            assertNotEquals(before.fileCrc(), after.fileCrc());
        } finally {
            org.apache.commons.io.FileUtils.deleteQuietly(tempDir);
        }
    }

    @Test
    public void planSelectsEffectiveMultiReleaseClassEntries()
            throws IOException {
        File tempDir = DecompilerTestSupport.createTargetTempDir("bytecode-jar-indexer-effective-mr"); //$NON-NLS-1$
        File jar = new File(tempDir, "multi-release.jar"); //$NON-NLS-1$
        try {
            createEffectiveMultiReleaseJar(jar);

            BytecodeJarIndexer.JarWork work = BytecodeJarIndexer.plan(jar);

            assertEquals(1, work.entries().size());
            assertEquals("META-INF/versions/" + Runtime.version().feature() + "/pkg/Base.class", //$NON-NLS-1$ //$NON-NLS-2$
                    work.entries().get(0).name());
        } finally {
            org.apache.commons.io.FileUtils.deleteQuietly(tempDir);
        }
    }

    @Test
    public void planFailureDoesNotProduceEmptyJarWork() {
        File tempDir = DecompilerTestSupport.createTargetTempDir("bytecode-jar-indexer-plan-failure"); //$NON-NLS-1$
        File jar = new File(tempDir, "missing.jar"); //$NON-NLS-1$
        try {
            assertNull(BytecodeJarIndexer.plan(jar));
        } finally {
            org.apache.commons.io.FileUtils.deleteQuietly(tempDir);
        }
    }

    @Test
    public void canceledIndexDoesNotReturnPartialJar() throws Exception {
        File tempDir = DecompilerTestSupport.createTargetTempDir("bytecode-jar-indexer-canceled"); //$NON-NLS-1$
        File jar = new File(tempDir, "canceled.jar"); //$NON-NLS-1$
        IProject project = ResourcesPlugin.getWorkspace().getRoot()
                .getProject("bytecode-jar-indexer-canceled-test-project"); //$NON-NLS-1$
        try {
            try (JarOutputStream output = new JarOutputStream(new FileOutputStream(jar))) {
                addClass(output, "pkg/First.class", emptyClassBytes("pkg/First")); //$NON-NLS-1$ //$NON-NLS-2$
                addClass(output, "pkg/Second.class", emptyClassBytes("pkg/Second")); //$NON-NLS-1$ //$NON-NLS-2$
            }
            if (project.exists()) {
                project.delete(true, true, new NullProgressMonitor());
            }
            project.create(new NullProgressMonitor());
            project.open(new NullProgressMonitor());
            IProjectDescription desc = project.getDescription();
            desc.setNatureIds(new String[]{JavaCore.NATURE_ID});
            project.setDescription(desc, new NullProgressMonitor());
            IJavaProject javaProject = JavaCore.create(project);
            DecompilerTestSupport.configureClasspathWithJre(javaProject);
            IPackageFragmentRoot root = DecompilerTestSupport.addJarToClasspathAndGetRoot(javaProject, jar);
            AtomicInteger cancellationChecks = new AtomicInteger();
            List<String> subTasks = new ArrayList<>();
            NullProgressMonitor monitor = new NullProgressMonitor() {
                @Override
                public boolean isCanceled() {
                    return cancellationChecks.incrementAndGet() > 1;
                }

                @Override
                public void subTask(String name) {
                    subTasks.add(name);
                }
            };

            try (Connection conn = openTestDatabase()) {
                assertNull(BytecodeJarIndexer.index(root, jar, BytecodeJarIndexer.plan(jar), conn, new Object(), monitor));
            }
            assertEquals(List.of("canceled.jar!pkg/First.class"), subTasks); //$NON-NLS-1$
        } finally {
            if (project.exists()) {
                project.delete(true, true, new NullProgressMonitor());
            }
            org.apache.commons.io.FileUtils.deleteQuietly(tempDir);
        }
    }

    @Test
    public void constructorDeclarationReferencesSkipSyntheticOuterParameter() throws Exception {
        File tempDir = DecompilerTestSupport.createTargetTempDir("bytecode-jar-indexer-synthetic-ctor-refs"); //$NON-NLS-1$
        File jar = new File(tempDir, "synthetic-constructor-declaration.jar"); //$NON-NLS-1$
        IProject project = ResourcesPlugin.getWorkspace().getRoot()
                .getProject("bytecode-jar-indexer-synthetic-ctor-ref-test-project"); //$NON-NLS-1$
        try {
            try (JarOutputStream output = new JarOutputStream(new FileOutputStream(jar))) {
                addClass(output, "pkg/Outer.class", emptyClassBytes("pkg/Outer")); //$NON-NLS-1$ //$NON-NLS-2$
                addClass(output, "pkg/Visible.class", emptyClassBytes("pkg/Visible")); //$NON-NLS-1$ //$NON-NLS-2$
                addClass(output, "pkg/Outer$Inner.class", innerClassWithSyntheticOuterConstructorBytes()); //$NON-NLS-1$
            }
            if (project.exists()) {
                project.delete(true, true, new NullProgressMonitor());
            }
            project.create(new NullProgressMonitor());
            project.open(new NullProgressMonitor());
            IProjectDescription desc = project.getDescription();
            desc.setNatureIds(new String[]{JavaCore.NATURE_ID});
            project.setDescription(desc, new NullProgressMonitor());
            IJavaProject javaProject = JavaCore.create(project);
            DecompilerTestSupport.configureClasspathWithJre(javaProject);
            IPackageFragmentRoot root = DecompilerTestSupport.addJarToClasspathAndGetRoot(javaProject, jar);

            BytecodeSearchIndex.JarIndex index;
            try (Connection conn = openTestDatabase()) {
                index = BytecodeJarIndexer.index(root, jar, BytecodeJarIndexer.plan(jar),
                        conn, new Object(), new NullProgressMonitor());
                assertNotNull(index);
                assertEquals(0, nonDeclarationTypeEntries(index, "Outer", "pkg.Outer").size()); //$NON-NLS-1$ //$NON-NLS-2$
                assertEquals(1, nonDeclarationTypeEntries(index, "Visible", "pkg.Visible").size()); //$NON-NLS-1$ //$NON-NLS-2$
            }
        } finally {
            if (project.exists()) {
                project.delete(true, true, new NullProgressMonitor());
            }
            org.apache.commons.io.FileUtils.deleteQuietly(tempDir);
        }
    }

    @Test
    public void throwsTypesOfGenericMethodsAreIndexedOnce() throws Exception {
        File tempDir = DecompilerTestSupport.createTargetTempDir("bytecode-jar-indexer-generic-throws"); //$NON-NLS-1$
        File jar = new File(tempDir, "generic-throws.jar"); //$NON-NLS-1$
        IProject project = ResourcesPlugin.getWorkspace().getRoot()
                .getProject("bytecode-jar-indexer-generic-throws-test-project"); //$NON-NLS-1$
        try {
            try (JarOutputStream output = new JarOutputStream(new FileOutputStream(jar))) {
                addClass(output, "pkg/Failure.class", emptyClassBytes("pkg/Failure")); //$NON-NLS-1$ //$NON-NLS-2$
                addClass(output, "pkg/Thrower.class", genericThrowerBytes()); //$NON-NLS-1$
            }
            if (project.exists()) {
                project.delete(true, true, new NullProgressMonitor());
            }
            project.create(new NullProgressMonitor());
            project.open(new NullProgressMonitor());
            IProjectDescription desc = project.getDescription();
            desc.setNatureIds(new String[]{JavaCore.NATURE_ID});
            project.setDescription(desc, new NullProgressMonitor());
            IJavaProject javaProject = JavaCore.create(project);
            DecompilerTestSupport.configureClasspathWithJre(javaProject);
            IPackageFragmentRoot root = DecompilerTestSupport.addJarToClasspathAndGetRoot(javaProject, jar);

            try (Connection conn = openTestDatabase()) {
                BytecodeSearchIndex.JarIndex index = BytecodeJarIndexer.index(root, jar, BytecodeJarIndexer.plan(jar),
                        conn, new Object(), new NullProgressMonitor());
                assertNotNull(index);
                List<BytecodeSearchEntry> failures = nonDeclarationTypeEntries(index, "Failure", "pkg.Failure"); //$NON-NLS-1$ //$NON-NLS-2$
                assertEquals(2, failures.size());
                for (BytecodeSearchEntry failure : failures) {
                    assertEquals(1, failure.getOccurrenceCount());
                }
            }
        } finally {
            if (project.exists()) {
                project.delete(true, true, new NullProgressMonitor());
            }
            org.apache.commons.io.FileUtils.deleteQuietly(tempDir);
        }
    }

    @Test
    public void syntheticFieldDeclarationsAndDescriptorsAreSkipped() throws Exception {
        File tempDir = DecompilerTestSupport.createTargetTempDir("bytecode-jar-indexer-synthetic-fields"); //$NON-NLS-1$
        File jar = new File(tempDir, "synthetic-fields.jar"); //$NON-NLS-1$
        IProject project = ResourcesPlugin.getWorkspace().getRoot()
                .getProject("bytecode-jar-indexer-synthetic-fields-test-project"); //$NON-NLS-1$
        try {
            try (JarOutputStream output = new JarOutputStream(new FileOutputStream(jar))) {
                addClass(output, "pkg/Hidden.class", emptyClassBytes("pkg/Hidden")); //$NON-NLS-1$ //$NON-NLS-2$
                addClass(output, "pkg/Visible.class", emptyClassBytes("pkg/Visible")); //$NON-NLS-1$ //$NON-NLS-2$
                addClass(output, "pkg/Holder.class", classWithSyntheticAndVisibleFieldsBytes()); //$NON-NLS-1$
            }
            if (project.exists()) {
                project.delete(true, true, new NullProgressMonitor());
            }
            project.create(new NullProgressMonitor());
            project.open(new NullProgressMonitor());
            IProjectDescription desc = project.getDescription();
            desc.setNatureIds(new String[]{JavaCore.NATURE_ID});
            project.setDescription(desc, new NullProgressMonitor());
            IJavaProject javaProject = JavaCore.create(project);
            DecompilerTestSupport.configureClasspathWithJre(javaProject);
            IPackageFragmentRoot root = DecompilerTestSupport.addJarToClasspathAndGetRoot(javaProject, jar);

            BytecodeSearchIndex.JarIndex index;
            try (Connection conn = openTestDatabase()) {
                index = BytecodeJarIndexer.index(root, jar, BytecodeJarIndexer.plan(jar),
                        conn, new Object(), new NullProgressMonitor());
                assertNotNull(index);
                assertEquals(0, fieldDeclarationEntries(index, "this$0").size()); //$NON-NLS-1$
                assertEquals(1, fieldDeclarationEntries(index, "visible").size()); //$NON-NLS-1$
                assertEquals(0, nonDeclarationTypeEntries(index, "Hidden", "pkg.Hidden").size()); //$NON-NLS-1$ //$NON-NLS-2$
                assertEquals(1, nonDeclarationTypeEntries(index, "Visible", "pkg.Visible").size()); //$NON-NLS-1$ //$NON-NLS-2$
            }
        } finally {
            if (project.exists()) {
                project.delete(true, true, new NullProgressMonitor());
            }
            org.apache.commons.io.FileUtils.deleteQuietly(tempDir);
        }
    }

    @Test
    public void nestedTypesNamedBeforeTheInnerClassesAttributeAlsoReferenceTheirOuterTypes() throws Exception {
        File tempDir = DecompilerTestSupport.createTargetTempDir("bytecode-jar-indexer-nested-supertypes"); //$NON-NLS-1$
        File jar = new File(tempDir, "nested-supertypes.jar"); //$NON-NLS-1$
        DecompilerTestSupport.BundleJarProjectSetup setup = null;
        try {
            try (JarOutputStream output = new JarOutputStream(new FileOutputStream(jar))) {
                addClass(output, "pkg/Subject.class", classNamingNestedTypesBytes()); //$NON-NLS-1$
            }
            setup = DecompilerTestSupport.createJavaProjectWithJar(jar,
                    "bytecode-jar-indexer-nested-supertypes-test-project"); //$NON-NLS-1$

            try (Connection conn = openTestDatabase()) {
                BytecodeSearchIndex.JarIndex index = BytecodeJarIndexer.index(setup.jarRoot(), jar,
                        BytecodeJarIndexer.plan(jar), conn, new Object(), new NullProgressMonitor());
                assertNotNull(index);
                for (String outer : List.of("Base", "Contract", "Shape", "Values")) { //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
                    assertEquals(outer, 1, nonDeclarationTypeEntries(index, outer, "pkg." + outer).size()); //$NON-NLS-1$
                }
            }
        } finally {
            if (setup != null) {
                setup.project().delete(true, true, new NullProgressMonitor());
            }
            org.apache.commons.io.FileUtils.deleteQuietly(tempDir);
        }
    }

    @Test
    public void typesWhichEncloseEachOtherDoNotAbortTheIndexing() throws Exception {
        File tempDir = DecompilerTestSupport.createTargetTempDir("bytecode-jar-indexer-cyclic-nesting"); //$NON-NLS-1$
        File jar = new File(tempDir, "cyclic-nesting.jar"); //$NON-NLS-1$
        DecompilerTestSupport.BundleJarProjectSetup setup = null;
        try {
            ClassWriter writer = new ClassWriter(0);
            writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "pkg/Subject", null, "pkg/First", null); //$NON-NLS-1$ //$NON-NLS-2$
            writer.visitInnerClass("pkg/First", "pkg/Second", "First", Opcodes.ACC_STATIC); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
            writer.visitInnerClass("pkg/Second", "pkg/First", "Second", Opcodes.ACC_STATIC); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
            writer.visitEnd();
            try (JarOutputStream output = new JarOutputStream(new FileOutputStream(jar))) {
                addClass(output, "pkg/Subject.class", writer.toByteArray()); //$NON-NLS-1$
            }
            setup = DecompilerTestSupport.createJavaProjectWithJar(jar,
                    "bytecode-jar-indexer-cyclic-nesting-test-project"); //$NON-NLS-1$

            try (Connection conn = openTestDatabase()) {
                BytecodeSearchIndex.JarIndex index = BytecodeJarIndexer.index(setup.jarRoot(), jar,
                        BytecodeJarIndexer.plan(jar), conn, new Object(), new NullProgressMonitor());
                assertNotNull(index);
                assertEquals(1, nonDeclarationTypeEntries(index, "First", "pkg.Second.First").size()); //$NON-NLS-1$ //$NON-NLS-2$
            }
        } finally {
            if (setup != null) {
                setup.project().delete(true, true, new NullProgressMonitor());
            }
            org.apache.commons.io.FileUtils.deleteQuietly(tempDir);
        }
    }

    /**
     * A class without a generic signature whose superclass, interface, permitted subclass and annotation
     * value are all nested types: ASM visits each of them before the {@code InnerClasses} entries.
     */
    private static byte[] classNamingNestedTypesBytes() {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "pkg/Subject", null, "pkg/Base$Parent", //$NON-NLS-1$ //$NON-NLS-2$
                new String[] { "pkg/Contract$Nested" }); //$NON-NLS-1$
        AnnotationVisitor annotation = writer.visitAnnotation("Lpkg/Marker;", true); //$NON-NLS-1$
        annotation.visit("value", Type.getObjectType("pkg/Values$Value")); //$NON-NLS-1$ //$NON-NLS-2$
        annotation.visitEnd();
        writer.visitPermittedSubclass("pkg/Shape$Square"); //$NON-NLS-1$
        writer.visitInnerClass("pkg/Base$Parent", "pkg/Base", "Parent", Opcodes.ACC_STATIC); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        writer.visitInnerClass("pkg/Contract$Nested", "pkg/Contract", "Nested", Opcodes.ACC_STATIC); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        writer.visitInnerClass("pkg/Shape$Square", "pkg/Shape", "Square", Opcodes.ACC_STATIC); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        writer.visitInnerClass("pkg/Values$Value", "pkg/Values", "Value", Opcodes.ACC_STATIC); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        writer.visitEnd();
        return writer.toByteArray();
    }

    /**
     * Indexes a JAR that contains a class annotated with four distinct kinds of
     * annotation element values:
     * <ul>
     *   <li>a {@code Class}-typed value (triggers {@code annotationVisitor.visit(name, Type)})</li>
     *   <li>an enum-constant value (triggers {@code annotationVisitor.visitEnum})</li>
     *   <li>an array of enum values (triggers {@code annotationVisitor.visitArray} and the nested
     *       {@code visitEnum} inside the array visitor)</li>
     *   <li>a nested-annotation value (triggers {@code annotationVisitor.visitAnnotation})</li>
     * </ul>
     * Exercises all four callback methods on the anonymous {@code AnnotationVisitor} returned by
     * {@code BytecodeJarIndexer.ClassIndex.annotationVisitor()}.
     */
    @Test
    public void annotationVisitorCallbacksAreCoveredByAnnotatedClass() throws Exception {
        File tempDir = DecompilerTestSupport.createTargetTempDir("bytecode-jar-indexer-annotation"); //$NON-NLS-1$
        IProject project = ResourcesPlugin.getWorkspace().getRoot()
                .getProject("bytecode-jar-indexer-annotation-test-project"); //$NON-NLS-1$
        try {
            // 1 — Build annotated class bytes with all four annotation-element flavours
            byte[] classBytes = buildAnnotatedClassBytes();

            // 2 — Package in a JAR
            File jar = new File(tempDir, "annotated.jar"); //$NON-NLS-1$
            try (JarOutputStream jos = new JarOutputStream(new FileOutputStream(jar))) {
                jos.putNextEntry(new JarEntry("pkg/Annotated.class")); //$NON-NLS-1$
                jos.write(classBytes);
                jos.closeEntry();
            }

            // 3 — Create a minimal Java project and add the JAR to its classpath
            if (project.exists()) {
                project.delete(true, true, new NullProgressMonitor());
            }
            project.create(new NullProgressMonitor());
            project.open(new NullProgressMonitor());
            IProjectDescription desc = project.getDescription();
            desc.setNatureIds(new String[]{JavaCore.NATURE_ID});
            project.setDescription(desc, new NullProgressMonitor());
            IJavaProject javaProject = JavaCore.create(project);
            DecompilerTestSupport.configureClasspathWithJre(javaProject);
            IPackageFragmentRoot root = DecompilerTestSupport.addJarToClasspathAndGetRoot(javaProject, jar);

            // 4 — Index: reader.accept() fires visitAnnotation on the class visitor which
            //     returns annotationVisitor(type); ASM then calls visit/visitEnum/visitArray/
            //     visitAnnotation on that visitor for each annotation element.
            BytecodeJarIndexer.JarWork work = BytecodeJarIndexer.plan(jar);
            try (Connection conn = openTestDatabase()) {
                BytecodeSearchIndex.JarIndex index = BytecodeJarIndexer.index(root, jar, work,
                        conn, new Object(), new NullProgressMonitor());
                assertNotNull(index);
            }
        } finally {
            if (project.exists()) {
                project.delete(true, true, new NullProgressMonitor());
            }
            org.apache.commons.io.FileUtils.deleteQuietly(tempDir);
        }
    }

    /**
     * Indexes a JAR that contains a synthetic {@code module-info.class} with every
     * kind of module directive: requires, exports (with named targets), opens (with
     * named targets), uses, provides, and a main-class attribute.
     * <p>
     * Exercises all methods in {@code BytecodeJarIndexer.ClassIndex.ModuleIndexer}:
     * {@code visitMainClass}, {@code visitRequire}, {@code visitExport},
     * {@code visitOpen}, {@code visitUse}, {@code visitProvide}, and
     * {@code addModuleReferences}.
     */
    @Test
    public void moduleIndexerCallbacksAreCoveredByModuleInfoClass() throws Exception {
        File tempDir = DecompilerTestSupport.createTargetTempDir("bytecode-jar-indexer-module"); //$NON-NLS-1$
        IProject project = ResourcesPlugin.getWorkspace().getRoot()
                .getProject("bytecode-jar-indexer-module-test-project"); //$NON-NLS-1$
        try {
            // 1 — Build module-info class bytes with all directive types
            byte[] moduleBytes = buildModuleInfoBytes();

            // 2 — Package in a JAR
            File jar = new File(tempDir, "module.jar"); //$NON-NLS-1$
            try (JarOutputStream jos = new JarOutputStream(new FileOutputStream(jar))) {
                jos.putNextEntry(new JarEntry("module-info.class")); //$NON-NLS-1$
                jos.write(moduleBytes);
                jos.closeEntry();
            }

            // 3 — Create a minimal Java project and add the JAR to its classpath
            if (project.exists()) {
                project.delete(true, true, new NullProgressMonitor());
            }
            project.create(new NullProgressMonitor());
            project.open(new NullProgressMonitor());
            IProjectDescription desc = project.getDescription();
            desc.setNatureIds(new String[]{JavaCore.NATURE_ID});
            project.setDescription(desc, new NullProgressMonitor());
            IJavaProject javaProject = JavaCore.create(project);
            DecompilerTestSupport.configureClasspathWithJre(javaProject);
            IPackageFragmentRoot root = DecompilerTestSupport.addJarToClasspathAndGetRoot(javaProject, jar);

            // 4 — Index: visitModule() sets moduleElement; the returned ModuleIndexer
            //     receives all directive callbacks; flush() processes the module branch.
            BytecodeJarIndexer.JarWork work = BytecodeJarIndexer.plan(jar);
            try (Connection conn = openTestDatabase()) {
                BytecodeSearchIndex.JarIndex index = BytecodeJarIndexer.index(root, jar, work,
                        conn, new Object(), new NullProgressMonitor());
                assertNotNull(index);
                List<BytecodeSearchEntry> moduleEntries = new ArrayList<>();
                index.collect(BytecodeSearchEntry.Kind.MODULE, null, null, true, moduleEntries::add);
                assertFalse(moduleEntries.isEmpty());
                // The module element, or the root itself when the root has no module description,
                // must round-trip through the stripped storage with its full handle.
                org.eclipse.jdt.core.IModuleDescription moduleDescription = root.getModuleDescription();
                String expectedHandle = (moduleDescription == null ? root : moduleDescription).getHandleIdentifier();
                assertTrue(moduleEntries.stream().anyMatch(e -> expectedHandle.equals(e.getElementHandle())));
            }
        } finally {
            if (project.exists()) {
                project.delete(true, true, new NullProgressMonitor());
            }
            org.apache.commons.io.FileUtils.deleteQuietly(tempDir);
        }
    }

    // ------------------------------------------------------------------
    // ASM class-file generators
    // ------------------------------------------------------------------

    /**
     * Produces a valid class file for {@code pkg.Annotated} whose class-level
     * annotations exercise every callback path on the anonymous AnnotationVisitor
     * returned by {@code ClassIndex.annotationVisitor()}:
     * <ul>
     *   <li>{@code @Retention(RUNTIME)} → {@code visitEnum("value", descriptor, "RUNTIME")}</li>
     *   <li>{@code @Target({METHOD})} → {@code visitArray("value")} then inner
     *       {@code visitEnum(null, descriptor, "METHOD")}</li>
     *   <li>custom annotation with {@code Class}-valued element → {@code visit("type", Type)}</li>
     *   <li>custom annotation with a nested annotation element →
     *       {@code visitAnnotation("meta", descriptor)}</li>
     * </ul>
     */
    private static byte[] buildAnnotatedClassBytes() {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "pkg/Annotated", null, "java/lang/Object", null); //$NON-NLS-1$ //$NON-NLS-2$

        // visitEnum: @Retention(RUNTIME)
        AnnotationVisitor retAv = cw.visitAnnotation("Ljava/lang/annotation/Retention;", true); //$NON-NLS-1$
        retAv.visitEnum("value", "Ljava/lang/annotation/RetentionPolicy;", "RUNTIME"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        retAv.visitEnd();

        // visitArray + inner visitEnum: @Target({METHOD})
        AnnotationVisitor tgtAv = cw.visitAnnotation("Ljava/lang/annotation/Target;", true); //$NON-NLS-1$
        AnnotationVisitor arrAv = tgtAv.visitArray("value"); //$NON-NLS-1$
        arrAv.visitEnum(null, "Ljava/lang/annotation/ElementType;", "METHOD"); //$NON-NLS-1$ //$NON-NLS-2$
        arrAv.visitEnd();
        tgtAv.visitEnd();

        // visit(name, Type): custom annotation with a Class-valued element
        AnnotationVisitor clsAv = cw.visitAnnotation("Lpkg/ClassAnnotation;", false); //$NON-NLS-1$
        clsAv.visit("type", Type.getType("Ljava/lang/String;")); //$NON-NLS-1$ //$NON-NLS-2$
        clsAv.visitEnd();

        // visitAnnotation(name, descriptor): custom annotation with a nested-annotation element
        AnnotationVisitor outerAv = cw.visitAnnotation("Lpkg/OuterAnnotation;", false); //$NON-NLS-1$
        AnnotationVisitor nestedAv = outerAv.visitAnnotation("meta", "Lpkg/InnerAnnotation;"); //$NON-NLS-1$ //$NON-NLS-2$
        nestedAv.visitEnd();
        outerAv.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] emptyClassBytes(String internalName) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null); //$NON-NLS-1$
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] classWithSyntheticAndVisibleFieldsBytes() {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, "pkg/Holder", null, //$NON-NLS-1$
                "java/lang/Object", null); //$NON-NLS-1$
        writer.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL | Opcodes.ACC_SYNTHETIC, "this$0", //$NON-NLS-1$
                "Lpkg/Hidden;", null, null).visitEnd(); //$NON-NLS-1$
        writer.visitField(Opcodes.ACC_PUBLIC, "visible", "Lpkg/Visible;", null, null).visitEnd(); //$NON-NLS-1$ //$NON-NLS-2$
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] innerClassWithSyntheticOuterConstructorBytes() {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, "pkg/Outer$Inner", null, //$NON-NLS-1$
                "java/lang/Object", null); //$NON-NLS-1$
        writer.visitInnerClass("pkg/Outer$Inner", "pkg/Outer", "Inner", Opcodes.ACC_PUBLIC); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        MethodVisitor constructor = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", //$NON-NLS-1$
                "(Lpkg/Outer;Lpkg/Visible;)V", null, null); //$NON-NLS-1$
        constructor.visitCode();
        constructor.visitVarInsn(Opcodes.ALOAD, 0);
        constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        constructor.visitInsn(Opcodes.RETURN);
        constructor.visitMaxs(1, 3);
        constructor.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] genericThrowerBytes() {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER | Opcodes.ACC_ABSTRACT, "pkg/Thrower", //$NON-NLS-1$
                "<E:Ljava/lang/Exception;>Ljava/lang/Object;", "java/lang/Object", null); //$NON-NLS-1$ //$NON-NLS-2$
        writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "run", "(Ljava/lang/Object;)V", //$NON-NLS-1$ //$NON-NLS-2$
                "<T:Ljava/lang/Object;>(TT;)V^Lpkg/Failure;^TE;", //$NON-NLS-1$
                new String[]{"pkg/Failure", "java/lang/Exception"}).visitEnd(); //$NON-NLS-1$ //$NON-NLS-2$
        writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "stop", "()V", //$NON-NLS-1$ //$NON-NLS-2$
                "()V^Lpkg/Failure;^TE;", //$NON-NLS-1$
                new String[]{"pkg/Failure", "java/lang/Exception"}).visitEnd(); //$NON-NLS-1$ //$NON-NLS-2$
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static List<BytecodeSearchEntry> nonDeclarationTypeEntries(BytecodeSearchIndex.JarIndex index,
            String name, String qualifiedName) throws Exception {
        List<BytecodeSearchEntry> entries = new ArrayList<>();
        Method kind = BytecodeSearchEntry.class.getDeclaredMethod("getKind"); //$NON-NLS-1$
        Method entryName = BytecodeSearchEntry.class.getDeclaredMethod("getName"); //$NON-NLS-1$
        Method entryQualifiedName = BytecodeSearchEntry.class.getDeclaredMethod("getQualifiedName"); //$NON-NLS-1$
        kind.setAccessible(true);
        entryName.setAccessible(true);
        entryQualifiedName.setAccessible(true);
        for (BytecodeSearchEntry entry : entries(index)) {
            if (!entry.isDeclaration()
                    && "TYPE".equals(kind.invoke(entry).toString()) //$NON-NLS-1$
                    && (name.equals(entryName.invoke(entry)) || qualifiedName.equals(entryQualifiedName.invoke(entry)))) {
                entries.add(entry);
            }
        }
        return entries;
    }

    private static List<BytecodeSearchEntry> fieldDeclarationEntries(BytecodeSearchIndex.JarIndex index, String name)
            throws Exception {
        List<BytecodeSearchEntry> entries = new ArrayList<>();
        Method kind = BytecodeSearchEntry.class.getDeclaredMethod("getKind"); //$NON-NLS-1$
        Method entryName = BytecodeSearchEntry.class.getDeclaredMethod("getName"); //$NON-NLS-1$
        kind.setAccessible(true);
        entryName.setAccessible(true);
        for (BytecodeSearchEntry entry : entries(index)) {
            if (entry.isDeclaration()
                    && "FIELD".equals(kind.invoke(entry).toString()) //$NON-NLS-1$
                    && name.equals(entryName.invoke(entry))) {
                entries.add(entry);
            }
        }
        return entries;
    }

    private static List<BytecodeSearchEntry> entries(BytecodeSearchIndex.JarIndex index) throws Exception {
        ClassLoader cl = BytecodeSearchIndex.class.getClassLoader();
        Class<?> kindClass = Class.forName("io.github.nbauma109.decompiler.search.BytecodeSearchEntry$Kind", true, cl); //$NON-NLS-1$
        Object[] kinds = (Object[]) kindClass.getMethod("values").invoke(null); //$NON-NLS-1$
        Class<?> consumerIface = Class.forName("io.github.nbauma109.decompiler.search.EntryStore$EntryConsumer", true, cl); //$NON-NLS-1$
        List<BytecodeSearchEntry> result = new ArrayList<>();
        Object consumer = Proxy.newProxyInstance(cl, new Class[]{consumerIface},
                (proxy, method, args) -> {
                    if ("accept".equals(method.getName())) { //$NON-NLS-1$
                        result.add((BytecodeSearchEntry) args[0]);
                    }
                    return null;
                });
        Method collectMethod = BytecodeSearchIndex.JarIndex.class.getDeclaredMethod("collect", //$NON-NLS-1$
                kindClass, String.class, String.class, boolean.class, consumerIface);
        collectMethod.setAccessible(true);
        for (Object kind : kinds) {
            collectMethod.invoke(index, kind, null, null, Boolean.TRUE, consumer);
        }
        return result;
    }

    private static Connection openTestDatabase() throws Exception {
        ClassLoader cl = BytecodeSearchIndex.class.getClassLoader();
        Class<?> sqliteStore = Class.forName("io.github.nbauma109.decompiler.search.SqliteEntryStore", true, cl); //$NON-NLS-1$
        Method m = sqliteStore.getDeclaredMethod("openInMemoryDatabase"); //$NON-NLS-1$
        m.setAccessible(true);
        return (Connection) m.invoke(null);
    }

    /**
     * Produces a valid {@code module-info.class} for the module {@code test.mymodule}
     * with one directive of every kind so that all ModuleIndexer callbacks fire:
     * <ul>
     *   <li>{@code visitMainClass} — main class attribute</li>
     *   <li>{@code visitRequire} — one requires directive</li>
     *   <li>{@code visitExport} with named target → {@code addModuleReferences}</li>
     *   <li>{@code visitOpen} with named target → {@code addModuleReferences}</li>
     *   <li>{@code visitUse} — uses directive</li>
     *   <li>{@code visitProvide} with a provider class</li>
     * </ul>
     */
    private static byte[] buildModuleInfoBytes() {
        ClassWriter cw = new ClassWriter(0);
        // ACC_MODULE marks a module-info compilation unit; class version must be >= V9
        cw.visit(Opcodes.V9, Opcodes.ACC_MODULE, "module-info", null, null, null); //$NON-NLS-1$

        ModuleVisitor mv = cw.visitModule("test.mymodule", 0, "1.0"); //$NON-NLS-1$ //$NON-NLS-2$
        mv.visitMainClass("pkg/Main");                                          // visitMainClass //$NON-NLS-1$
        mv.visitRequire("java.base", Opcodes.ACC_MANDATED, null);               // visitRequire //$NON-NLS-1$
        mv.visitExport("pkg/exported", 0, "other.module");                      // visitExport + addModuleReferences //$NON-NLS-1$ //$NON-NLS-2$
        mv.visitOpen("pkg/opened", 0, "other.module");                          // visitOpen + addModuleReferences //$NON-NLS-1$ //$NON-NLS-2$
        mv.visitUse("pkg/MyService");                                           // visitUse //$NON-NLS-1$
        mv.visitProvide("pkg/MyService", "pkg/MyServiceImpl");                  // visitProvide //$NON-NLS-1$ //$NON-NLS-2$
        mv.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    // ------------------------------------------------------------------
    // Shared JAR helpers (original test)
    // ------------------------------------------------------------------

    private static void createJar(File jar)
            throws IOException {
        try (JarOutputStream output = new JarOutputStream(new FileOutputStream(jar))) {
            addEntry(output, "pkg/Base.class"); //$NON-NLS-1$
            addEntry(output, "META-INF/versions/11/pkg/Base.class"); //$NON-NLS-1$
            addEntry(output, "META-INF/versions/21/pkg/Other.class"); //$NON-NLS-1$
        }
    }

    private static void createEffectiveMultiReleaseJar(File jar)
            throws IOException {
        try (JarOutputStream output = new JarOutputStream(new FileOutputStream(jar), multiReleaseManifest())) {
            addEntry(output, "pkg/Base.class"); //$NON-NLS-1$
            addEntry(output, "META-INF/versions/9/pkg/Base.class"); //$NON-NLS-1$
            addEntry(output, "META-INF/versions/" + Runtime.version().feature() + "/pkg/Base.class"); //$NON-NLS-1$ //$NON-NLS-2$
            addEntry(output, "META-INF/versions/" + (Runtime.version().feature() + 1) + "/pkg/Base.class"); //$NON-NLS-1$ //$NON-NLS-2$
        }
    }

    private static Manifest multiReleaseManifest() {
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0"); //$NON-NLS-1$
        manifest.getMainAttributes().put(new Attributes.Name("Multi-Release"), "true"); //$NON-NLS-1$ //$NON-NLS-2$
        return manifest;
    }

    private static void addEntry(JarOutputStream output, String name)
            throws IOException {
        output.putNextEntry(new JarEntry(name));
        output.write(new byte[] { 0, 0, 0, 0 });
        output.closeEntry();
    }

    private static void addClass(JarOutputStream output, String name, byte[] bytes)
            throws IOException {
        output.putNextEntry(new JarEntry(name));
        output.write(bytes);
        output.closeEntry();
    }
}
