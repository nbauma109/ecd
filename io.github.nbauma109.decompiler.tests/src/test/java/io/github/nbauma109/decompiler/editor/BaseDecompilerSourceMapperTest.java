/*******************************************************************************
 * © 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.editor;

import com.heliosdecompiler.transformerapi.decompilers.RealignStatus;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertNotNull;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.apache.commons.io.FileUtils;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.Path;
import org.eclipse.core.resources.IFolder;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IProjectDescription;
import org.eclipse.core.resources.IWorkspaceRoot;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.jdt.core.IClasspathEntry;
import org.eclipse.jdt.core.ICompilationUnit;
import org.eclipse.jdt.core.IClassFile;
import org.eclipse.jdt.core.IJavaProject;
import org.eclipse.jdt.core.IPackageFragment;
import org.eclipse.jdt.core.IPackageFragmentRoot;
import org.eclipse.jdt.core.IType;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jface.preference.IPreferenceStore;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import io.github.nbauma109.decompiler.JavaDecompilerPlugin;
import io.github.nbauma109.decompiler.testutil.DecompilerTestSupport;
import io.github.nbauma109.decompiler.testutil.DecompilerTestSupport.BundleJarProjectSetup;

public class BaseDecompilerSourceMapperTest {

    private static final String PACKAGE_COM_EXAMPLE_FOO_BAR = "com.example.foo.bar";
    private static final String VERSION_SEPARATOR = " version ";
    private static final String TRANSFORMER_API_LABEL = " as part of transformer-api ";
    private static final String TRANSFORMER_API_VERSION_KEY = "transformer-api-version";
    private static final String HELLO_WORLD_CLASS_PATH = "target/classes/HelloWorld.class";

    private IProject project;
    private IJavaProject javaProject;
    private BaseDecompilerSourceMapper vineflower;
    private BaseDecompilerSourceMapper jdCore;

    @Before
    public void setUp() throws CoreException {
        vineflower = new BaseDecompilerSourceMapper("");
        jdCore = new BaseDecompilerSourceMapper("JD-Core");

        String projectName = "BaseDecompilerSourceMapperTestProject_" + System.currentTimeMillis();
        IWorkspaceRoot workspaceRoot = ResourcesPlugin.getWorkspace().getRoot();

        project = workspaceRoot.getProject(projectName);
        if (project.exists()) {
            project.delete(true, true, null);
        }

        project.create(null);
        project.open(null);

        IProjectDescription description = project.getDescription();
        description.setNatureIds(new String[] { JavaCore.NATURE_ID });
        project.setDescription(description, null);

        javaProject = JavaCore.create(project);

        IFolder sourceFolder = project.getFolder("src");
        if (!sourceFolder.exists()) {
            sourceFolder.create(true, true, null);
        }

        IFolder outputFolder = project.getFolder("bin");
        if (!outputFolder.exists()) {
            outputFolder.create(true, true, null);
        }

        javaProject.setOutputLocation(outputFolder.getFullPath(), null);

        IClasspathEntry[] classpath = new IClasspathEntry[] {
                JavaCore.newSourceEntry(sourceFolder.getFullPath())
        };
        javaProject.setRawClasspath(classpath, null);
    }

    @After
    public void tearDown() throws CoreException {
        if (project != null && project.exists()) {
            project.delete(true, true, null);
        }
    }

    @Test
    public void testIsSourceLookupEligible() throws CoreException {
        IType typeInFooBar = createType(PACKAGE_COM_EXAMPLE_FOO_BAR, "SampleOne");

        assertTrue(vineflower.isSourceLookupEligible(typeInFooBar, new String[0]));
        assertFalse(vineflower.isSourceLookupEligible(typeInFooBar, new String[] { PACKAGE_COM_EXAMPLE_FOO_BAR }));
        assertFalse(vineflower.isSourceLookupEligible(typeInFooBar, new String[] { "com.example.foo" }));
        assertTrue(vineflower.isSourceLookupEligible(typeInFooBar, new String[] { "com.example.food" }));

        IType typeInFoobar = createType("com.foobar", "SampleTwo");
        assertTrue(vineflower.isSourceLookupEligible(typeInFoobar, new String[] { "com.foo" }));

        assertTrue(vineflower.isSourceLookupEligible(typeInFooBar, new String[] { "", "com.other" }));
        assertTrue(vineflower.isSourceLookupEligible(null, new String[] { "com.example" }));
    }


    @Test
    public void testIsSourceLookupEligibleStringOverload() throws CoreException {
        IType typeInFooBar = createType(PACKAGE_COM_EXAMPLE_FOO_BAR, "SampleThree");

        assertFalse(vineflower.isSourceLookupEligible(typeInFooBar, "com.other, com.example.foo"));
        assertTrue(vineflower.isSourceLookupEligible(typeInFooBar, "com.other,com.example.food"));
        assertTrue(vineflower.isSourceLookupEligible(typeInFooBar, "com.other,"));
        assertTrue(vineflower.isSourceLookupEligible(typeInFooBar, ""));
        assertTrue(vineflower.isSourceLookupEligible(typeInFooBar, (String) null));
    }

    @Test
    public void sourceMapperDoesNotDecompileSourceTypes() throws CoreException {
        IType source = createType(PACKAGE_COM_EXAMPLE_FOO_BAR, "SourceOnly");
        assertNull(vineflower.findSource(source));
    }

    @Test
    public void sourceMapperReturnsAttachedArchiveSourceInsteadOfDecompiling() throws IOException, CoreException {
        File directory = DecompilerTestSupport.createTargetTempDir("mapper-attached-source");
        BundleJarProjectSetup setup = null;
        IPreferenceStore preferences = JavaDecompilerPlugin.getDefault().getPreferenceStore();
        boolean originalIgnore = preferences.getBoolean(JavaDecompilerPlugin.IGNORE_EXISTING);
        boolean originalAttach = preferences.getBoolean(JavaDecompilerPlugin.ATTACH_SOURCE);
        boolean originalDefault = preferences.getBoolean(JavaDecompilerPlugin.DEFAULT_EDITOR);
        try {
            preferences.setValue(JavaDecompilerPlugin.IGNORE_EXISTING, false);
            preferences.setValue(JavaDecompilerPlugin.ATTACH_SOURCE, false);
            preferences.setValue(JavaDecompilerPlugin.DEFAULT_EDITOR, false);
            File fixture = DecompilerTestSupport.resolveBundleEntryAsFile(
                    "io.github.nbauma109.decompiler.tests", "src/test/resources/test-with-field.jar");
            File binary = new File(directory, "binary.jar");
            Files.copy(fixture.toPath(), binary.toPath());
            setup = DecompilerTestSupport.createJavaProjectWithJar(binary, "mapper-attached-source-project");
            File archive = new File(directory, "sources.jar");
            String source = "package fixture; public class Outer { public class Inner { } }";
            try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(archive.toPath()))) {
                output.putNextEntry(new JarEntry("fixture/Outer.java"));
                output.write(source.getBytes(StandardCharsets.UTF_8));
                output.closeEntry();
            }
            IPackageFragmentRoot root = setup.jarRoot();
            root.attachSource(Path.fromOSString(archive.getAbsolutePath()), null, null);
            IClassFile outer = root.getPackageFragment("fixture").getClassFile("Outer.class");
            char[] mapped = vineflower.findSource(outer.getType());
            assertNotNull(mapped);
            assertEquals(source, new String(mapped));
            assertTrue(vineflower.isAttachedSource());
            assertEquals(source, new String(vineflower.findSource(outer.getType())));
        } finally {
            preferences.setValue(JavaDecompilerPlugin.IGNORE_EXISTING, originalIgnore);
            preferences.setValue(JavaDecompilerPlugin.ATTACH_SOURCE, originalAttach);
            preferences.setValue(JavaDecompilerPlugin.DEFAULT_EDITOR, originalDefault);
            try {
                if (setup != null && setup.project().exists()) {
                    setup.project().delete(true, true, null);
                }
            } finally {
                FileUtils.deleteQuietly(directory);
            }
        }
    }

    @Test
    public void classDirectoryDecompilesWithRealignmentAndMetadata() throws IOException, CoreException {
        File directory = DecompilerTestSupport.createTargetTempDir("mapper-class-directory");
        IPreferenceStore preferences = JavaDecompilerPlugin.getDefault().getPreferenceStore();
        boolean originalIgnore = preferences.getBoolean(JavaDecompilerPlugin.IGNORE_EXISTING);
        boolean originalAttach = preferences.getBoolean(JavaDecompilerPlugin.ATTACH_SOURCE);
        boolean originalAlign = preferences.getBoolean(JavaDecompilerPlugin.ALIGN);
        boolean originalMetadata = preferences.getBoolean(JavaDecompilerPlugin.PREF_DISPLAY_METADATA);
        boolean originalLineNumbers = preferences.getBoolean(JavaDecompilerPlugin.PREF_DISPLAY_LINE_NUMBERS);
        try {
            Files.copy(new File(HELLO_WORLD_CLASS_PATH).toPath(), new File(directory, "HelloWorld.class").toPath());
            IPackageFragmentRoot root = DecompilerTestSupport.addJarToClasspathAndGetRoot(javaProject, directory);
            assertFalse(root.isArchive());
            IClassFile classFile = root.getPackageFragment("").getClassFile("HelloWorld.class");
            assertTrue(classFile.exists());
            preferences.setValue(JavaDecompilerPlugin.IGNORE_EXISTING, true);
            preferences.setValue(JavaDecompilerPlugin.ATTACH_SOURCE, false);
            preferences.setValue(JavaDecompilerPlugin.ALIGN, true);
            preferences.setValue(JavaDecompilerPlugin.PREF_DISPLAY_METADATA, true);
            preferences.setValue(JavaDecompilerPlugin.PREF_DISPLAY_LINE_NUMBERS, false);
            char[] result = vineflower.findSource(classFile.getType());
            assertNotNull(result);
            String source = new String(result);
            assertTrue(source.contains("class HelloWorld"));
            assertTrue(source.contains("Hello World!"));
            assertTrue(source.contains("Parsed and realigned with jd-util"));
            assertFalse(vineflower.isAttachedSource());
            assertFalse(preferences.getBoolean(JavaDecompilerPlugin.PREF_DISPLAY_LINE_NUMBERS));
        } finally {
            preferences.setValue(JavaDecompilerPlugin.IGNORE_EXISTING, originalIgnore);
            preferences.setValue(JavaDecompilerPlugin.ATTACH_SOURCE, originalAttach);
            preferences.setValue(JavaDecompilerPlugin.ALIGN, originalAlign);
            preferences.setValue(JavaDecompilerPlugin.PREF_DISPLAY_METADATA, originalMetadata);
            preferences.setValue(JavaDecompilerPlugin.PREF_DISPLAY_LINE_NUMBERS, originalLineNumbers);
            javaProject.setRawClasspath(new IClasspathEntry[0], null);
            FileUtils.deleteQuietly(directory);
        }
    }

    @Test
    public void methodPatchingIsOnByDefaultAndCanBeSwitchedOff() {
        IPreferenceStore preferences = JavaDecompilerPlugin.getDefault().getPreferenceStore();
        boolean original = preferences.getBoolean(JavaDecompilerPlugin.PATCH_METHODS);
        try {
            assertTrue(preferences.getDefaultBoolean(JavaDecompilerPlugin.PATCH_METHODS));
            preferences.setValue(JavaDecompilerPlugin.PATCH_METHODS, true);
            String patching = jdCore.decompile(new File(HELLO_WORLD_CLASS_PATH));
            preferences.setValue(JavaDecompilerPlugin.PATCH_METHODS, false);
            String notPatching = jdCore.decompile(new File(HELLO_WORLD_CLASS_PATH));
            // nothing to patch in this class: both ways give its source
            assertTrue(patching.contains("Hello World!"));
            assertTrue(notPatching.contains("Hello World!"));
        } finally {
            preferences.setValue(JavaDecompilerPlugin.PATCH_METHODS, original);
        }
    }

    @Test
    public void reportIncludesExceptionDetails() {
        StringBuilder source = new StringBuilder("class Example {}");
        vineflower.printDecompileReport(source, "fixture.class",
                Collections.singletonList(new IOException("fixture read error")), RealignStatus.TURNED_OFF);
        assertTrue(source.toString().contains("Caught exceptions:"));
        assertTrue(source.toString().contains("java.io.IOException: fixture read error"));
        assertTrue(source.toString().contains("Realignment is turned off."));
    }

    @Test
    public void formatterAppliesPreferencesAndPreservesInvalidSource() {
        IPreferenceStore preferences = JavaDecompilerPlugin.getDefault().getPreferenceStore();
        boolean original = preferences.getBoolean(JavaDecompilerPlugin.USE_ECLIPSE_FORMATTER);
        FormattingMapper mapper = new FormattingMapper();
        try {
            preferences.setValue(JavaDecompilerPlugin.USE_ECLIPSE_FORMATTER, false);
            assertEquals("class Example{}", mapper.format("  class Example{}  "));
            preferences.setValue(JavaDecompilerPlugin.USE_ECLIPSE_FORMATTER, true);
            String formatted = mapper.format("class Example{void work(){int value=1;}}");
            assertTrue(formatted.contains("int value = 1;"));
            assertTrue(formatted.contains("class Example {"));
            assertEquals("class {", mapper.format("class {"));
        } finally {
            preferences.setValue(JavaDecompilerPlugin.USE_ECLIPSE_FORMATTER, original);
        }
    }

    private static final class FormattingMapper extends BaseDecompilerSourceMapper {
        private FormattingMapper() {
            super("");
        }

        private String format(String source) {
            return formatSource(source);
        }
    }

    @Test
    public void testPrintDecompileReport() {
        StringBuilder source = new StringBuilder("class A {}");
        vineflower.printDecompileReport(source, "path/to/file", Collections.emptyList(), RealignStatus.PARSE_ERROR);
        assertEquals("class A {}\n"
                + "\n"
                + "/*\n"
                + "\tDECOMPILATION REPORT\n"
                + "\n"
                + "\tDecompiled from: path/to/file\n"
                + "\tTotal time: "
                + vineflower.getDecompilationTime()
                + " ms\n"
                + "\t\n"
                + "\tDecompiled with "
                + vineflower.getDecompilerName()
                + VERSION_SEPARATOR
                + vineflower.getDecompilerVersion()
                + TRANSFORMER_API_LABEL
                + vineflower.getVersion(TRANSFORMER_API_VERSION_KEY)
                + " (https://github.com/nbauma109/transformer-api).\n"
                + "\tParse and realign phase failed with ParseException. Please report issue to https://github.com/nbauma109/jd-util/issues.\n"
                + "*/", source.toString());
    }

    @Test
    public void testDecompileRealignmentTurnedOff() {
        IPreferenceStore prefs = JavaDecompilerPlugin.getDefault().getPreferenceStore();
        prefs.setValue(JavaDecompilerPlugin.PREF_DISPLAY_METADATA, true);
        prefs.setValue(JavaDecompilerPlugin.ALIGN, false);
        File file = new File(HELLO_WORLD_CLASS_PATH);
        String decompiledOutput = vineflower.decompile(file);
        assertEqualsIgnoreEOL("public class HelloWorld {\r\n"
                + "\tpublic static void main(String[] args) {\r\n"
                + "\t\tSystem.out.println(\"Hello World!\");// 3\r\n"
                + "\t}// 4\r\n"
                + "}\n"
                + "\n"
                + "/*\n"
                + "\tDECOMPILATION REPORT\n"
                + "\n"
                + "\tDecompiled from: "
                + file.getAbsolutePath()
                + "\n"
                + "\tTotal time: "
                + vineflower.getDecompilationTime()
                + " ms\n"
                + "\t\n"
                + "\tDecompiled with "
                + vineflower.getDecompilerName()
                + VERSION_SEPARATOR
                + vineflower.getDecompilerVersion()
                + TRANSFORMER_API_LABEL
                + vineflower.getVersion(TRANSFORMER_API_VERSION_KEY)
                + " (https://github.com/nbauma109/transformer-api).\n"
                + "\tRealignment is turned off.\n"
                + "*/", decompiledOutput);
    }

    @Test
    public void testTemporaryDebugAlignmentRealignsWithoutChangingPreferences() {
        JavaDecompilerPlugin plugin = JavaDecompilerPlugin.getDefault();
        IPreferenceStore preferences = plugin.getPreferenceStore();
        boolean originalAlignment = preferences.getBoolean(JavaDecompilerPlugin.ALIGN);
        boolean originalMetadata = preferences.getBoolean(JavaDecompilerPlugin.PREF_DISPLAY_METADATA);
        boolean originalLineNumbers = preferences.getBoolean(JavaDecompilerPlugin.PREF_DISPLAY_LINE_NUMBERS);
        try {
            preferences.setValue(JavaDecompilerPlugin.ALIGN, false);
            preferences.setValue(JavaDecompilerPlugin.PREF_DISPLAY_METADATA, true);
            preferences.setValue(JavaDecompilerPlugin.PREF_DISPLAY_LINE_NUMBERS, false);
            assertFalse(plugin.isDebug());

            plugin.toggleTemporaryDebugAlignment();
            try {
                assertTrue(plugin.isDebug());
                String source = vineflower.decompile(new File(HELLO_WORLD_CLASS_PATH));
                assertTrue(source.contains("Parsed and realigned with jd-util"));
                assertFalse(preferences.getBoolean(JavaDecompilerPlugin.ALIGN));
                assertFalse(preferences.getBoolean(JavaDecompilerPlugin.PREF_DISPLAY_LINE_NUMBERS));
            } finally {
                plugin.toggleTemporaryDebugAlignment();
            }

            assertFalse(plugin.isDebug());
        } finally {
            preferences.setValue(JavaDecompilerPlugin.ALIGN, originalAlignment);
            preferences.setValue(JavaDecompilerPlugin.PREF_DISPLAY_METADATA, originalMetadata);
            preferences.setValue(JavaDecompilerPlugin.PREF_DISPLAY_LINE_NUMBERS, originalLineNumbers);
        }
    }

    @Test
    public void testTemporaryDebugAlignmentDoesNotDisablePersistentAlignment() {
        JavaDecompilerPlugin plugin = JavaDecompilerPlugin.getDefault();
        IPreferenceStore preferences = plugin.getPreferenceStore();
        boolean originalAlignment = preferences.getBoolean(JavaDecompilerPlugin.ALIGN);
        try {
            preferences.setValue(JavaDecompilerPlugin.ALIGN, true);
            assertTrue(plugin.isDebug());

            plugin.toggleTemporaryDebugAlignment();
            try {
                assertTrue(plugin.isDebug());
            } finally {
                plugin.toggleTemporaryDebugAlignment();
            }

            assertTrue(plugin.isDebug());
            assertTrue(preferences.getBoolean(JavaDecompilerPlugin.ALIGN));
        } finally {
            preferences.setValue(JavaDecompilerPlugin.ALIGN, originalAlignment);
        }
    }

    @Test
    public void testDecompileParsedAndRealigned() {
        IPreferenceStore prefs = JavaDecompilerPlugin.getDefault().getPreferenceStore();
        prefs.setValue(JavaDecompilerPlugin.PREF_DISPLAY_METADATA, true);
        prefs.setValue(JavaDecompilerPlugin.ALIGN, true);
        File file = new File(HELLO_WORLD_CLASS_PATH);
        String decompiledOutput = vineflower.decompile(file);
        assertEquals("/*   */ public class HelloWorld {\n"
                + "/*   */   public static void main(String[] args) {\n"
                + "/* 3 */     System.out.println(\"Hello World!\");\n"
                + "/*   */   }\n"
                + "/*   */ }\n"
                + "\n"
                + "\n"
                + "/*\n"
                + "\tDECOMPILATION REPORT\n"
                + "\n"
                + "\tDecompiled from: "
                + file.getAbsolutePath()
                + "\n"
                + "\tTotal time: "
                + vineflower.getDecompilationTime()
                + " ms\n"
                + "\t\n"
                + "\tDecompiled with "
                + vineflower.getDecompilerName()
                + VERSION_SEPARATOR
                + vineflower.getDecompilerVersion()
                + TRANSFORMER_API_LABEL
                + vineflower.getVersion(TRANSFORMER_API_VERSION_KEY)
                + " (https://github.com/nbauma109/transformer-api).\n"
                + "\tParsed and realigned with jd-util "
                + vineflower.getVersion("JD-Util-Version")
                + " (https://github.com/nbauma109/jd-util).\n"
                + "*/", decompiledOutput);
    }

    @Test
    public void testDecompileNativelyRealigned() {
        IPreferenceStore prefs = JavaDecompilerPlugin.getDefault().getPreferenceStore();
        prefs.setValue(JavaDecompilerPlugin.PREF_DISPLAY_METADATA, true);
        prefs.setValue(JavaDecompilerPlugin.ALIGN, true);
        File file = new File(HELLO_WORLD_CLASS_PATH);
        String decompiledOutput = jdCore.decompile(file);
        assertEquals("/*   */ public class HelloWorld {\n"
                + "/*   */   public static void main(String[] args) {\n"
                + "/* 3 */     System.out.println(\"Hello World!\");\n"
                + "/*   */   }\n"
                + "/*   */ }\n"
                + "\n"
                + "\n"
                + "/*\n"
                + "\tDECOMPILATION REPORT\n"
                + "\n"
                + "\tDecompiled from: "
                + file.getAbsolutePath()
                + "\n"
                + "\tTotal time: "
                + jdCore.getDecompilationTime()
                + " ms\n"
                + "\t\n"
                + "\tDecompiled and natively realigned with "
                + jdCore.getDecompilerName()
                + VERSION_SEPARATOR
                + jdCore.getDecompilerVersion()
                + TRANSFORMER_API_LABEL
                + jdCore.getVersion(TRANSFORMER_API_VERSION_KEY)
                + " (https://github.com/nbauma109/transformer-api).\n"
                + "*/", decompiledOutput);
    }

    private static void assertEqualsIgnoreEOL(String expected, String actual) {
        String normalizedExpected = expected.replace("\r\n", "\n");
        String normalizedActual = actual.replace("\r\n", "\n");
        assertEquals(normalizedExpected, normalizedActual);
    }

    private IType createType(String packageName, String typeName) throws CoreException {
        IFolder sourceFolder = project.getFolder("src");
        IPackageFragmentRoot root = javaProject.getPackageFragmentRoot(sourceFolder);

        IPackageFragment packageFragment = root.createPackageFragment(packageName, true, null);

        StringBuilder source = new StringBuilder();
        source.append("package ").append(packageName).append(";\n\n");
        source.append("public class ").append(typeName).append(" {\n");
        source.append("}\n");

        ICompilationUnit unit = packageFragment.createCompilationUnit(typeName + ".java", source.toString(), true, null);
        return unit.getType(typeName);
    }
}
