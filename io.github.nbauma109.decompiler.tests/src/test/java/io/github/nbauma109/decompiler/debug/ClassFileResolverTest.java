/*******************************************************************************
 * © 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.debug;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.apache.commons.io.FileUtils;
import org.eclipse.core.runtime.Path;
import org.eclipse.jdt.core.IClassFile;
import org.eclipse.jdt.core.IPackageFragment;
import org.eclipse.jdt.core.IPackageFragmentRoot;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import io.github.nbauma109.decompiler.testutil.DecompilerTestSupport;
import io.github.nbauma109.decompiler.testutil.DecompilerTestSupport.BundleJarProjectSetup;

@SuppressWarnings("restriction")
public class ClassFileResolverTest {

    private BundleJarProjectSetup setup;
    private File directory;
    private IClassFile outer;
    private IClassFile inner;

    @Before
    public void setUp() throws Exception {
        directory = DecompilerTestSupport.createTargetTempDir("debug-class-file-resolver");
        setup = DecompilerTestSupport.createJavaProjectWithBundleJar("io.github.nbauma109.decompiler.tests",
                "src/test/resources/test-with-field.jar", "debug-class-file-resolver-project");
        IPackageFragment fragment = setup.jarRoot().getPackageFragment("fixture");
        outer = fragment.getClassFile("Outer.class");
        inner = fragment.getClassFile("Outer$Inner.class");
        assertTrue(outer.exists());
        assertTrue(inner.exists());
    }

    @After
    public void tearDown() throws Exception {
        try {
            if (setup != null && setup.project().exists()) {
                setup.project().delete(true, true, null);
            }
        } finally {
            FileUtils.deleteQuietly(directory);
        }
    }

    @Test
    public void resolvesBinaryTypesAndNormalizesInternalNames() {
        assertEquals(outer, ClassFileResolver.resolveClassFileByTypeName("fixture.Outer").orElseThrow());
        assertEquals(outer, ClassFileResolver.resolveClassFileByTypeName(" fixture/Outer ").orElseThrow());
        assertEquals(outer, ClassFileResolver.resolveClassFileByTypeName("fixture.Outer$Inner").orElseThrow());
    }

    @Test
    public void ignoresBlankUnknownAndUnsupportedArtifacts() {
        assertTrue(ClassFileResolver.resolveClassFileByTypeName(null).isEmpty());
        assertTrue(ClassFileResolver.resolveClassFileByTypeName(" ").isEmpty());
        assertTrue(ClassFileResolver.resolveClassFileByTypeName("fixture.NoSuchBinaryType").isEmpty());
        assertTrue(ClassFileResolver.resolveClassFile(null).isEmpty());
        assertTrue(ClassFileResolver.resolveClassFile(new Object()).isEmpty());
    }

    @Test
    public void distinguishesMissingAndAttachedSources() throws Exception {
        IClassFile missing = setup.jarRoot().getPackageFragment("fixture").getClassFile("Missing.class");
        assertFalse(ClassFileResolver.hasRealSource(null));
        assertFalse(ClassFileResolver.hasAttachedSource(null));
        assertFalse(ClassFileResolver.hasRealSource(missing));
        assertFalse(ClassFileResolver.hasAttachedSource(missing));
        assertFalse(ClassFileResolver.hasAttachedSource(outer));
        attachSource();
        assertTrue(ClassFileResolver.hasAttachedSource(outer));
        assertTrue(ClassFileResolver.hasAttachedSource(inner));
        assertTrue(ClassFileResolver.hasRealSource(outer));
        assertFalse(DecompileBufferPopulator.ensureDecompiled(outer));
    }

    @Test
    public void bufferPopulatorRejectsMissingClassFiles() {
        IClassFile missing = setup.jarRoot().getPackageFragment("fixture").getClassFile("Missing.class");
        assertFalse(DecompileBufferPopulator.ensureDecompiled(null));
        assertFalse(DecompileBufferPopulator.ensureDecompiled(missing));
        assertFalse(DecompileBufferPopulator.wasDecompiled(null));
        assertFalse(DecompileBufferPopulator.wasDecompiled(missing));
    }

    private void attachSource() throws Exception {
        File archive = new File(directory, "sources.jar");
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(archive.toPath()))) {
            output.putNextEntry(new JarEntry("fixture/Outer.java"));
            output.write("package fixture; public class Outer { public class Inner { } }"
                    .getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
        }
        IPackageFragmentRoot root = setup.jarRoot();
        root.attachSource(Path.fromOSString(archive.getAbsolutePath()), null, null);
    }
}
