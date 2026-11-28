/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.source.attach.attacher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.eclipse.core.resources.IFolder;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.IPath;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.Path;
import org.eclipse.jdt.core.IClasspathEntry;
import org.eclipse.jdt.core.IPackageFragmentRoot;
import org.eclipse.jdt.core.JavaCore;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import io.github.nbauma109.decompiler.source.attach.testutil.SourceAttachTestSupport;
import io.github.nbauma109.decompiler.source.attach.testutil.SourceAttachTestSupport.SingleLibrarySetup;

public class InternalBasedSourceAttacherTest {

    @Rule
    public TemporaryFolder directory = new TemporaryFolder();

    private final List<IProject> projects = new ArrayList<>();
    private SingleLibrarySetup setup;
    private File source;

    @Before
    public void setUp() throws Exception {
        setup = SourceAttachTestSupport.createSingleLibraryProjectFromBundleJar(
                "io.github.nbauma109.decompiler.source.attach.tests", "target/lib/commons-io.jar",
                "internal-source-attacher-test", projects);
        source = directory.newFile("sources.jar");
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(source.toPath()))) {
            output.putNextEntry(new JarEntry("org/apache/commons/io/FileUtils.java"));
            output.write("package org.apache.commons.io; public class FileUtils {}"
                    .getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
        }
    }

    @After
    public void tearDown() throws Exception {
        for (IProject project : projects) {
            if (project.exists()) {
                project.delete(true, true, null);
            }
        }
    }

    @Test
    public void attachesArchiveAndRepeatingSameAttachmentIsSuccessful() throws Exception {
        InternalBasedSourceAttacherImpl36 attacher = new InternalBasedSourceAttacherImpl36();
        IPackageFragmentRoot root = setup.root();

        assertTrue(attacher.attachSource(root, source));
        assertEquals(source.getCanonicalFile(), root.getSourceAttachmentPath().toFile().getCanonicalFile());
        assertTrue(attacher.attachSource(root, source));
        assertEquals(source.getCanonicalFile(), root.getSourceAttachmentPath().toFile().getCanonicalFile());
    }

    @Test
    public void attachesSourceToClasspathVariableLibrary() throws Exception {
        String binaryVariable = "ECD_COVERAGE_BINARY";
        String sourceVariable = "SOURCE_ATTACHER";
        IPath previousBinary = JavaCore.getClasspathVariable(binaryVariable);
        IPath previousSource = JavaCore.getClasspathVariable(sourceVariable);
        try {
            File binary = setup.binaryJar();
            JavaCore.setClasspathVariable(binaryVariable, Path.fromOSString(binary.getParent()), null);
            IClasspathEntry entry = JavaCore.newVariableEntry(
                    new Path(binaryVariable).append(binary.getName()), null, null);
            setup.javaProject().setRawClasspath(new IClasspathEntry[] { entry }, null);
            IPackageFragmentRoot root = setup.javaProject().getPackageFragmentRoot(binary.getAbsolutePath());
            assertTrue(root.exists());

            assertTrue(new InternalBasedSourceAttacherImpl36().attachSource(root, source));

            assertEquals(source.getCanonicalFile(), root.getSourceAttachmentPath().toFile().getCanonicalFile());
            IClasspathEntry updated = setup.javaProject().getRawClasspath()[0];
            assertEquals(IClasspathEntry.CPE_VARIABLE, updated.getEntryKind());
            assertEquals(new Path(sourceVariable).append(source.getName()), updated.getSourceAttachmentPath());
            assertEquals(source.getParentFile().getCanonicalFile(),
                    JavaCore.getClasspathVariable(sourceVariable).toFile().getCanonicalFile());
        } finally {
            setup.javaProject().setRawClasspath(new IClasspathEntry[0], null);
            JavaCore.setClasspathVariables(new String[] { binaryVariable, sourceVariable },
                    new IPath[] { previousBinary, previousSource }, null);
        }
    }

    @Test
    public void rejectsNullAndSourceRoots() throws Exception {
        InternalBasedSourceAttacherImpl36 attacher = new InternalBasedSourceAttacherImpl36();
        assertFalse(attacher.attachSource(null, source));

        IFolder folder = setup.project().getFolder("src");
        folder.create(true, true, new NullProgressMonitor());
        IClasspathEntry library = setup.javaProject().getRawClasspath()[0];
        setup.javaProject().setRawClasspath(new IClasspathEntry[] {
                library, JavaCore.newSourceEntry(folder.getFullPath()) }, null);
        IPackageFragmentRoot sourceRoot = setup.javaProject().getPackageFragmentRoot(folder);
        assertEquals(IPackageFragmentRoot.K_SOURCE, sourceRoot.getKind());
        assertFalse(attacher.attachSource(sourceRoot, source));
    }
}
