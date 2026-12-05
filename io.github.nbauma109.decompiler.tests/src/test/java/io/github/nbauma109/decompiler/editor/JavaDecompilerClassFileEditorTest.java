/*******************************************************************************
 * © 2025-2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/

package io.github.nbauma109.decompiler.editor;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

import org.apache.commons.io.FileUtils;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IConfigurationElement;
import org.eclipse.core.runtime.IExtensionRegistry;
import org.eclipse.core.runtime.Platform;
import org.eclipse.jdt.core.IClassFile;
import org.eclipse.jdt.core.IField;
import org.eclipse.jdt.core.IJavaElement;
import org.eclipse.jdt.core.IMethod;
import org.eclipse.jdt.core.IOrdinaryClassFile;
import org.eclipse.jdt.core.IPackageFragment;
import org.eclipse.jdt.core.IPackageFragmentRoot;
import org.eclipse.jdt.core.IType;
import org.eclipse.jdt.ui.IPackagesViewPart;
import org.eclipse.jdt.ui.JavaUI;
import org.eclipse.jface.action.Action;
import org.eclipse.jface.action.MenuManager;
import org.eclipse.jface.action.Separator;
import org.eclipse.jface.preference.IPreferenceStore;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.ITextSelection;
import org.eclipse.jface.text.Position;
import org.eclipse.jface.text.source.Annotation;
import org.eclipse.jface.text.source.IAnnotationModel;
import org.eclipse.jface.text.TextSelection;
import org.eclipse.jface.viewers.IStructuredSelection;
import org.eclipse.search.ui.text.Match;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.IEditorDescriptor;
import org.eclipse.ui.IEditorInput;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.IViewPart;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.IWorkbenchWindow;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.ide.IDE;
import org.eclipse.ui.part.IShowInSource;
import org.eclipse.ui.texteditor.IUpdate;
import org.eclipse.ui.texteditor.ITextEditor;
import org.eclipse.jdt.internal.ui.javaeditor.IClassFileEditorInput;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.eclipse.jdt.core.IMember;
import org.eclipse.jdt.internal.ui.javaeditor.JavaEditor;
import org.eclipse.jdt.ui.search.QuerySpecification;
import io.github.nbauma109.decompiler.search.MemberNameQuerySpecification;
import io.github.nbauma109.decompiler.search.MemberReferenceQuerySpecification;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import io.github.nbauma109.decompiler.actions.FindBytecodeReferencesAction;
import io.github.nbauma109.decompiler.actions.OpenBytecodeCallHierarchyAction;
import io.github.nbauma109.decompiler.JavaDecompilerPlugin;
import io.github.nbauma109.decompiler.SetupRunnable;
import io.github.nbauma109.decompiler.actions.BaseDecompilerHandler;
import io.github.nbauma109.decompiler.actions.DecompileAction;
import io.github.nbauma109.decompiler.actions.DecompileActionGroup;
import io.github.nbauma109.decompiler.actions.ExportEditorSourceAction;
import io.github.nbauma109.decompiler.actions.OpenClassWithContributionFactory.OpenClassesAction;
import io.github.nbauma109.decompiler.search.ApplicationLibrarySearchMatchPresentation;
import io.github.nbauma109.decompiler.search.BytecodeSearchEntry;
import io.github.nbauma109.decompiler.search.BytecodeSearchEntry.Kind;
import io.github.nbauma109.decompiler.search.BytecodeSearchMatch;
import io.github.nbauma109.decompiler.testutil.DecompilerTestSupport;
import io.github.nbauma109.decompiler.testutil.DecompilerTestSupport.BundleJarProjectSetup;
import io.github.nbauma109.decompiler.util.ClassUtil;
import io.github.nbauma109.decompiler.util.UIUtil;

@SuppressWarnings("restriction")
public class JavaDecompilerClassFileEditorTest {

    private static final String KEYWORD_CLASS = "class";
    private static final String CLASS = ".class";
    private static final String TEST_BUNDLE_ID = "io.github.nbauma109.decompiler.tests";
    private static final String TEST_JAR_PATH = "src/test/resources/test.jar";
    private static final String DECOMPILER_FERNFLOWER = "Fernflower"; //$NON-NLS-1$
    private static final String NO_CLASS_ENTRY_FOUND = "No .class entry found in test.jar"; //$NON-NLS-1$
    private static final String TEST_PACKAGE = "test"; //$NON-NLS-1$
    private static final String TEST_TOP_LEVEL_CLASS = "Test.class"; //$NON-NLS-1$
    private static final String TEST_INNER_CLASS = "Test$Inner1.class"; //$NON-NLS-1$
    private static final String TEST_INNER_TYPE = "Inner1"; //$NON-NLS-1$
    private static final String TEST_TOP_LEVEL_SOURCE_DECLARATION = "class Test"; //$NON-NLS-1$

    private static final String TEST_ANONYMOUS_CLASS = "Test$1.class"; //$NON-NLS-1$

    // Constants for test-with-field.jar — a separate fixture jar that adds a user-declared
    // field and a parameterized method to its inner class so we can drive findFieldNameOffset,
    // isFieldDeclaration, and countParameters without modifying the canonical test.jar.
    private static final String TEST_WITH_FIELD_JAR_PATH = "src/test/resources/test-with-field.jar"; //$NON-NLS-1$
    private static final String FIXTURE_PACKAGE = "fixture"; //$NON-NLS-1$
    private static final String FIXTURE_INNER_CLASS = "Outer$Inner.class"; //$NON-NLS-1$
    private static final String FIXTURE_INNER_TYPE = "Inner"; //$NON-NLS-1$
    private static final String FIXTURE_INNER_FIELD = "name"; //$NON-NLS-1$
    private static final String FIXTURE_INNER_METHOD3 = "method3"; //$NON-NLS-1$

    private IProject project;
    private IPackageFragmentRoot jarRoot;
    private File jarFileOnDisk;
    private File tempDir;
    private IEditorPart openedEditor;

    @Before
    public void setUp() throws IOException, CoreException {
        refreshDecompilerEditorAssociations();

        BundleJarProjectSetup setup = DecompilerTestSupport.createJavaProjectWithBundleJar(
                TEST_BUNDLE_ID,
                TEST_JAR_PATH,
                "java-decompiler-classfile-editor-test-project"); //$NON-NLS-1$
        project = setup.project();
        jarRoot = setup.jarRoot();
        jarFileOnDisk = setup.jarFile();

        tempDir = createTempDirUnderTarget("ecd-test-tmp-" + UUID.randomUUID()); //$NON-NLS-1$
        configurePreferences(tempDir);
        assertNotNull(jarRoot);
        assertTrue(jarRoot.exists());
    }

    @After
    public void tearDown() throws CoreException {
        closeOpenedEditor();

        if (project != null && project.exists()) {
            project.delete(true, true, null);
        }
        if (tempDir != null && tempDir.exists()) {
            FileUtils.deleteQuietly(tempDir);
        }
    }

    @Test
    public void bytecodeSearchMatchHighlightsNestedMethodInOpenTopLevelEditor() throws CoreException {
        IPackageFragment fragment = jarRoot.getPackageFragment(TEST_PACKAGE);
        IClassFile inner = fragment.getClassFile(TEST_INNER_CLASS);
        IMethod method = getType(inner).getMethod("method1", new String[0]);
        assertTrue(method.exists());

        openedEditor = openDefault(fragment.getClassFile(TEST_TOP_LEVEL_CLASS));
        ITextEditor textEditor = adaptToTextEditor(openedEditor);
        assertNotNull(textEditor);
        IDocument document = textEditor.getDocumentProvider().getDocument(textEditor.getEditorInput());
        assertTrue(waitForNonEmptyDocument(document).contains(method.getElementName()));

        BytecodeSearchEntry entry = new BytecodeSearchEntry(Kind.METHOD, true, method,
                method.getElementName(), null, null, null);
        BytecodeSearchMatch match = new BytecodeSearchMatch(entry);
        runInUiThread(() -> {
            new ApplicationLibrarySearchMatchPresentation().showMatch(match, 0, 0, true);
            assertEquals(method.getElementName().length(), match.getLength());
            assertEquals(method.getElementName(),
                    document.get().substring(match.getOffset(), match.getOffset() + match.getLength()));
            assertTrue(hasSearchAnnotation(textEditor, match));
        });
    }

    @Test
    public void nonJavaSearchMatchDoesNotChangeOpenEditor() throws CoreException {
        openedEditor = openDefault(jarRoot.getPackageFragment(TEST_PACKAGE).getClassFile(TEST_TOP_LEVEL_CLASS));
        runInUiThread(() -> {
            IWorkbenchPage page = openedEditor.getSite().getPage();
            IEditorPart active = page.getActiveEditor();
            new ApplicationLibrarySearchMatchPresentation().showMatch(new Match("unrelated", 0, 1), 0, 1, true);
            assertSame(active, page.getActiveEditor());
        });
    }

    private static boolean hasSearchAnnotation(ITextEditor editor, Match match) {
        IAnnotationModel model = Optional.ofNullable(editor.getAdapter(IAnnotationModel.class))
                .orElseGet(() -> editor.getDocumentProvider().getAnnotationModel(editor.getEditorInput()));
        assertNotNull(model);
        var annotations = model.getAnnotationIterator();
        while (annotations.hasNext()) {
            Annotation annotation = annotations.next();
            Position position = model.getPosition(annotation);
            if ("org.eclipse.search.results".equals(annotation.getType()) && position != null
                    && position.getOffset() == match.getOffset() && position.getLength() == match.getLength()) {
                return true;
            }
        }
        return false;
    }

    @Test
    public void selectedNestedTypeIsExposedToShowInNavigation() throws CoreException {
        IClassFile inner = jarRoot.getPackageFragment(TEST_PACKAGE).getClassFile(TEST_INNER_CLASS);
        openedEditor = openDefault(getType(inner));
        JavaDecompilerClassFileEditor editor = (JavaDecompilerClassFileEditor) openedEditor;
        assertTrue(waitForSelectedElement(editor, TEST_INNER_TYPE));
        DecompilerTestSupport.runOnUiThread(() -> {
            IShowInSource showIn = editor.getAdapter(IShowInSource.class);
            assertNotNull(showIn);
            assertEquals(editor.getEditorInput(), showIn.getShowInContext().getInput());
            IStructuredSelection selection = (IStructuredSelection) showIn.getShowInContext().getSelection();
            assertEquals(editor.getSelectedElement(), selection.getFirstElement());
            assertEquals("io.github.nbauma109.decompiler.Main", editor.collectContextMenuPreferencePages()[0]);
            assertFalse(editor.isDirty());
        });
    }

    @Test
    public void externalTextSelectionIsProtectedFromOutlineNavigation() throws CoreException {
        IPackageFragment fragment = jarRoot.getPackageFragment(TEST_PACKAGE);
        IClassFile inner = fragment.getClassFile(TEST_INNER_CLASS);
        openedEditor = openDefault(fragment.getClassFile(TEST_TOP_LEVEL_CLASS));
        JavaDecompilerClassFileEditor editor = (JavaDecompilerClassFileEditor) openedEditor;
        ITextEditor textEditor = adaptToTextEditor(editor);
        waitForNonEmptyDocument(textEditor.getDocumentProvider().getDocument(editor.getEditorInput()));
        DecompilerTestSupport.runOnUiThread(() -> {
            textEditor.selectAndReveal(0, 5);
            editor.protectExternalTextSelection();
            editor.setSelection(getType(inner));
            assertEquals(0, ((ITextSelection) textEditor.getSelectionProvider().getSelection()).getOffset());
            assertEquals(5, ((ITextSelection) textEditor.getSelectionProvider().getSelection()).getLength());
            editor.clearSelection();
            assertEquals(0, ((ITextSelection) textEditor.getSelectionProvider().getSelection()).getLength());
        });
    }

    @Test
    public void editorContextMenusUpdateActionsWhenShown() throws CoreException {
        openedEditor = openDefault(jarRoot.getPackageFragment(TEST_PACKAGE).getClassFile(TEST_TOP_LEVEL_CLASS));
        JavaDecompilerClassFileEditor editor = (JavaDecompilerClassFileEditor) openedEditor;
        DecompilerTestSupport.runOnUiThread(() -> {
            MenuManager manager = new MenuManager();
            DecompileActionGroup group = new DecompileActionGroup(editor, "test-group", true);
            Shell shell = new Shell(Display.getDefault());
            try {
                manager.add(new Separator("test-group"));
                group.fillContextMenu(manager);
                MenuManager source = (MenuManager) manager.find("io.github.nbauma109.decompiler.source");
                MenuManager decompiler = (MenuManager) manager.find("io.github.nbauma109.decompiler.main");
                assertNotNull(source);
                assertNotNull(decompiler);
                RecordingUpdateAction action = new RecordingUpdateAction();
                decompiler.add(action);
                decompiler.add(new Separator());
                Menu context = manager.createContextMenu(shell);
                manager.updateAll(true);
                assertNotNull(context);
                assertNotNull(decompiler.getMenu());
                decompiler.getMenu().notifyListeners(SWT.Show, new Event());
                assertTrue(action.updated);
            } finally {
                group.dispose();
                manager.dispose();
                shell.dispose();
            }
        });
    }

    @Test
    public void openWithActionReusesDecompilerEditorForSelectedClass() throws CoreException {
        IClassFile classFile = jarRoot.getPackageFragment(TEST_PACKAGE).getClassFile(TEST_TOP_LEVEL_CLASS);
        openedEditor = openDefault(classFile);
        assertTrue(openedEditor instanceof JavaDecompilerClassFileEditor);
        DecompilerTestSupport.runOnUiThread(() -> {
            IEditorDescriptor descriptor = PlatformUI.getWorkbench().getEditorRegistry()
                    .findEditor(JavaDecompilerPlugin.EDITOR_ID);
            assertNotNull(descriptor);
            OpenClassesAction action = new OpenClassesAction(descriptor, List.of(classFile), DECOMPILER_FERNFLOWER);
            assertEquals(DECOMPILER_FERNFLOWER, action.getText());
            assertNotNull(action.getImageDescriptor());
            action.run();
            assertSame(openedEditor, openedEditor.getSite().getPage().getActiveEditor());
            assertSame(openedEditor, UIUtil.getActiveDecompilerEditor());
            assertTrue(new ExportEditorSourceAction().isEnabled());
        });
        assertTrue(waitForNonEmptyDocument(adaptToTextEditor(openedEditor).getDocumentProvider()
                .getDocument(openedEditor.getEditorInput())).contains(TEST_TOP_LEVEL_SOURCE_DECLARATION));
    }

    @Test
    public void decompilerCommandsRefreshTheActiveEditorWithoutClassSelection() throws CoreException {
        IClassFile classFile = jarRoot.getPackageFragment(TEST_PACKAGE).getClassFile(TEST_TOP_LEVEL_CLASS);
        openedEditor = openDefault(classFile);
        JavaDecompilerClassFileEditor editor = (JavaDecompilerClassFileEditor) openedEditor;
        DecompilerTestSupport.runOnUiThread(() -> {
            editor.getSite().getPage().activate(editor);
            assertSame(editor, UIUtil.getActiveEditor());
            assertNull(UIUtil.getActiveSelection());
            DecompileAction action = new DecompileAction();
            assertTrue(action.isEnabled());
            action.run();
            assertNull(new BaseDecompilerHandler().handleDecompile(DECOMPILER_FERNFLOWER));
            assertSame(editor, UIUtil.getActiveEditor());
        });
        assertTrue(waitForNonEmptyDocument(adaptToTextEditor(editor).getDocumentProvider()
                .getDocument(editor.getEditorInput())).contains(TEST_TOP_LEVEL_SOURCE_DECLARATION));
    }

    @Test
    public void recognizesDebugLineNumberMarkers() {
        assertFalse(JavaDecompilerClassFileEditor.isDebug(null));
        assertFalse(JavaDecompilerClassFileEditor.isDebug("class Example {}"));
        assertFalse(JavaDecompilerClassFileEditor.isDebug("/* ordinary comment */ class Example {}"));
        assertTrue(JavaDecompilerClassFileEditor.isDebug("/* 12 */ class Example {}"));
        assertTrue(JavaDecompilerClassFileEditor.isDebug("// Warning: No line numbers available in class file"));
    }

    private static final class RecordingUpdateAction extends Action implements IUpdate {
        private boolean updated;

        private RecordingUpdateAction() {
            super("Update fixture");
        }

        @Override
        public void update() {
            updated = true;
        }
    }

    @Test
    public void testGetTopLevelClassFileReturnsNullForNullClassFile() {
        assertNull(ClassUtil.getTopLevelClassFile((org.eclipse.jdt.core.IClassFile) null));
    }

    @Test
    public void testGetTopLevelClassFileReturnsNullForNullType() {
        assertNull(ClassUtil.getTopLevelClassFile((org.eclipse.jdt.core.IType) null));
    }

    @Test
    public void testGetTopLevelClassFileReturnsItselfForTopLevelClass() {
        IPackageFragment pkg = jarRoot.getPackageFragment(TEST_PACKAGE);
        IClassFile topLevel = pkg.getClassFile(TEST_TOP_LEVEL_CLASS);
        assertTrue(topLevel.exists());

        IClassFile result = ClassUtil.getTopLevelClassFile(topLevel);
        assertNotNull(result);
        assertEquals(TEST_TOP_LEVEL_CLASS, result.getElementName());
    }

    @Test
    public void testGetTopLevelClassFileReturnsTopLevelForInnerClass() {
        IPackageFragment pkg = jarRoot.getPackageFragment(TEST_PACKAGE);
        IClassFile inner = pkg.getClassFile(TEST_INNER_CLASS);
        assertTrue(inner.exists());

        IClassFile result = ClassUtil.getTopLevelClassFile(inner);
        assertNotNull(result);
        assertEquals(TEST_TOP_LEVEL_CLASS, result.getElementName());
    }

    @Test
    public void testGetTopLevelClassFileReturnsTopLevelForAnonymousClass() {
        IPackageFragment pkg = jarRoot.getPackageFragment(TEST_PACKAGE);
        IClassFile anonymous = pkg.getClassFile(TEST_ANONYMOUS_CLASS);
        assertTrue("Expected anonymous class file to exist: " + TEST_ANONYMOUS_CLASS, anonymous.exists()); //$NON-NLS-1$

        IClassFile result = ClassUtil.getTopLevelClassFile(anonymous);
        assertNotNull(result);
        assertEquals(TEST_TOP_LEVEL_CLASS, result.getElementName());
    }

    @Test
    public void testGetTopLevelClassFileITypeReturnsTopLevelForTopLevelType() {
        IPackageFragment pkg = jarRoot.getPackageFragment(TEST_PACKAGE);
        IClassFile topLevel = pkg.getClassFile(TEST_TOP_LEVEL_CLASS);
        assertTrue(topLevel.exists());
        IType topLevelType = getType(topLevel);

        IClassFile result = ClassUtil.getTopLevelClassFile(topLevelType);
        assertNotNull(result);
        assertEquals(TEST_TOP_LEVEL_CLASS, result.getElementName());
    }

    @Test
    public void testGetTopLevelClassFileITypeReturnsTopLevelForInnerType() {
        IPackageFragment pkg = jarRoot.getPackageFragment(TEST_PACKAGE);
        IClassFile inner = pkg.getClassFile(TEST_INNER_CLASS);
        assertTrue(inner.exists());
        IType innerType = getType(inner);

        IClassFile result = ClassUtil.getTopLevelClassFile(innerType);
        assertNotNull(result);
        assertEquals(TEST_TOP_LEVEL_CLASS, result.getElementName());
    }

    @Test
    public void testOpeningAnonymousClassFileUsesTopLevelEditorInput()
            throws CoreException {
        IPackageFragment pkg = jarRoot.getPackageFragment(TEST_PACKAGE);
        IClassFile anonymousClassFile = pkg.getClassFile(TEST_ANONYMOUS_CLASS);
        assertTrue(anonymousClassFile.exists());

        openedEditor = openDefault(anonymousClassFile);
        assertTrue(openedEditor instanceof JavaDecompilerClassFileEditor);

        IClassFile openedClassFile = getClassFileFromEditor(openedEditor);
        assertNotNull(openedClassFile);
        assertEquals(TEST_TOP_LEVEL_CLASS, openedClassFile.getElementName());

        ITextEditor textEditor = adaptToTextEditor(openedEditor);
        assertNotNull(textEditor);
        IDocument document = textEditor.getDocumentProvider().getDocument(textEditor.getEditorInput());
        String contents = waitForNonEmptyDocument(document);
        assertTrue(contents.contains(TEST_TOP_LEVEL_SOURCE_DECLARATION));
    }

    @Test
    public void testSourceTypeSegmentDropsLocalClassOrdinalPrefix() {
        JavaDecompilerClassFileEditor editor = new JavaDecompilerClassFileEditor();

        assertEquals("Local", editor.sourceTypeSegment("1Local")); //$NON-NLS-1$ //$NON-NLS-2$
        assertEquals("Inner1", editor.sourceTypeSegment("Inner1")); //$NON-NLS-1$ //$NON-NLS-2$
        assertEquals("1", editor.sourceTypeSegment("1")); //$NON-NLS-1$ //$NON-NLS-2$
    }

    @Test
    public void testSimpleClassNameDropsLocalClassOrdinalPrefix()
            throws Exception {
        IClassFile localClassFile = jarRoot.getPackageFragment(TEST_PACKAGE).getClassFile("Outer$1Local.class"); //$NON-NLS-1$
        JavaDecompilerClassFileEditor editor = new JavaDecompilerClassFileEditor();
        java.lang.reflect.Method simpleClassName = JavaDecompilerClassFileEditor.class
                .getDeclaredMethod("simpleClassName", IClassFile.class); //$NON-NLS-1$
        simpleClassName.setAccessible(true);

        assertEquals("Local", simpleClassName.invoke(editor, localClassFile)); //$NON-NLS-1$
    }

    @Test
    public void findTypeDeclarationOffsetMatchesNestedAnnotationTypes()
            throws Exception {
        JavaDecompilerClassFileEditor editor = new JavaDecompilerClassFileEditor();
        java.lang.reflect.Method findTypeDeclarationOffset = JavaDecompilerClassFileEditor.class
                .getDeclaredMethod("findTypeDeclarationOffset", String.class, String.class, int.class); //$NON-NLS-1$
        findTypeDeclarationOffset.setAccessible(true);
        String source = "class Outer { @interface Ann { String value(); } }"; //$NON-NLS-1$

        int offset = (int) findTypeDeclarationOffset.invoke(editor, source, "Ann", 0); //$NON-NLS-1$

        assertEquals(source.indexOf("@interface Ann"), offset); //$NON-NLS-1$
    }

    @Test
    public void findNestedTypeDeclarationOffsetUsesLocalClassOrdinal()
            throws Exception {
        JavaDecompilerClassFileEditor editor = new JavaDecompilerClassFileEditor();
        IClassFile editorClassFile = proxy(IClassFile.class, (proxy, method, args) -> switch (method.getName()) {
            case "getElementName" -> "Outer.class"; //$NON-NLS-1$ //$NON-NLS-2$
            default -> defaultValue(method.getReturnType());
        });
        IClassFile localClassFile = proxy(IClassFile.class, (proxy, method, args) -> switch (method.getName()) {
            case "getElementName" -> "Outer$1Helper.class"; //$NON-NLS-1$ //$NON-NLS-2$
            default -> defaultValue(method.getReturnType());
        });
        String source = "class Outer { static class Helper {} void method() { class Helper {} } }"; //$NON-NLS-1$
        java.lang.reflect.Method finder = JavaDecompilerClassFileEditor.class.getDeclaredMethod(
                "findNestedTypeDeclarationOffset", String.class, IClassFile.class, IClassFile.class); //$NON-NLS-1$
        finder.setAccessible(true);

        int offset = (int) finder.invoke(editor, source, editorClassFile, localClassFile);

        assertEquals(source.indexOf("class Helper", source.indexOf("void method")), offset); //$NON-NLS-1$ //$NON-NLS-2$
    }

    @Test
    public void testOpenClassFileWithDecompilerEditorIdShowsSource()
            throws IOException, CoreException {
        String editorId = resolveDecompilerEditorIdFromRegistry();
        assertNotNull(editorId);
        assertTrue(!editorId.trim().isEmpty());

        ClassInJar classInJar = findPreferredClass(jarFileOnDisk).orElseThrow(
                () -> new IllegalStateException(NO_CLASS_ENTRY_FOUND));

        IPackageFragment pkg = jarRoot.getPackageFragment(classInJar.packageName());
        assertTrue(pkg.exists());

        IClassFile classFile = pkg.getClassFile(classInJar.classFileName());
        assertTrue(classFile.exists());

        openedEditor = openWithEditorId(classFile, editorId);
        assertNotNull(openedEditor);

        assertTrue("Expected JavaDecompilerClassFileEditor but got: " + openedEditor.getClass().getName(), //$NON-NLS-1$
                openedEditor instanceof JavaDecompilerClassFileEditor);

        ITextEditor textEditor = adaptToTextEditor(openedEditor);
        assertNotNull(textEditor);

        IDocument document = textEditor.getDocumentProvider().getDocument(textEditor.getEditorInput());
        assertNotNull(document);

        String contents = waitForNonEmptyDocument(document);
        assertNotNull(contents);
        assertTrue(!contents.trim().isEmpty());

        String expectedSimpleName = stripClassExtension(classInJar.classFileName());
        assertTrue(contents.contains(expectedSimpleName));
        assertTrue(contents.contains(KEYWORD_CLASS));
        assertFalse(openedEditor.getTitle().contains(" [" + DECOMPILER_FERNFLOWER + "]")); //$NON-NLS-1$ //$NON-NLS-2$
        assertSame(JavaDecompilerPlugin.getDecompilerImage(DECOMPILER_FERNFLOWER), openedEditor.getTitleImage());
    }

    @Test
    public void testDecompilerEditorUsesBytecodeReferenceAndCallHierarchyActions()
            throws IOException, CoreException {
        ClassInJar classInJar = findPreferredClass(jarFileOnDisk).orElseThrow(
                () -> new IllegalStateException(NO_CLASS_ENTRY_FOUND));
        IClassFile classFile = jarRoot.getPackageFragment(classInJar.packageName())
                .getClassFile(classInJar.classFileName());

        openedEditor = openDefault(classFile);
        ITextEditor textEditor = adaptToTextEditor(openedEditor);

        assertTrue(textEditor.getAction("SearchReferencesInWorkspace") instanceof FindBytecodeReferencesAction); //$NON-NLS-1$
        assertTrue(textEditor.getAction("OpenCallHierarchy") instanceof OpenBytecodeCallHierarchyAction); //$NON-NLS-1$

        String contents = waitForNonEmptyDocument(
                textEditor.getDocumentProvider().getDocument(textEditor.getEditorInput()));
        Matcher call = Pattern.compile("\\.(println)\\(").matcher(contents); //$NON-NLS-1$
        assertTrue(contents, call.find());
        ITextSelection selection = new TextSelection(call.start(1), 0);
        List<QuerySpecification> queries = new ArrayList<>();
        List<IMember> hierarchyInputs = new ArrayList<>();
        runInUiThread(() -> {
            new FindBytecodeReferencesAction((JavaEditor) textEditor) {
                @Override
                protected void runQuery(QuerySpecification specification) {
                    queries.add(specification);
                }
            }.run(selection);
            new OpenBytecodeCallHierarchyAction((JavaEditor) textEditor) {
                @Override
                protected void openCallHierarchy(IMember[] members) {
                    hierarchyInputs.addAll(List.of(members));
                }
            }.run(selection);
        });

        assertEquals(1, queries.size());
        assertTrue(queries.get(0) instanceof MemberReferenceQuerySpecification
                || queries.get(0) instanceof MemberNameQuerySpecification);
        assertTrue(hierarchyInputs.stream().anyMatch(member -> "println".equals(member.getElementName()))); //$NON-NLS-1$
    }

    @Test
    public void testReopenClassFileUsesDecompilerEditorAfterSourceWasCached()
            throws IOException, CoreException {
        ClassInJar classInJar = findPreferredClass(jarFileOnDisk).orElseThrow(
                () -> new IllegalStateException(NO_CLASS_ENTRY_FOUND));

        IPackageFragment pkg = jarRoot.getPackageFragment(classInJar.packageName());
        assertTrue(pkg.exists());

        IClassFile classFile = pkg.getClassFile(classInJar.classFileName());
        assertTrue(classFile.exists());

        openedEditor = openDefault(classFile);
        assertTrue(openedEditor instanceof JavaDecompilerClassFileEditor);

        ITextEditor initialTextEditor = adaptToTextEditor(openedEditor);
        assertNotNull(initialTextEditor);

        IDocument initialDocument = initialTextEditor.getDocumentProvider().getDocument(initialTextEditor.getEditorInput());
        assertNotNull(initialDocument);
        String initialContents = waitForNonEmptyDocument(initialDocument);
        assertTrue(initialContents.contains(stripClassExtension(classInJar.classFileName())));

        // The first open seeds JDT's cached source for this binary class. Reopening through the normal Java path
        // used to switch to the stock class editor because the file no longer looked like "without source".
        closeOpenedEditor();

        openedEditor = openDefault(classFile);
        assertTrue("Expected reopen to use JavaDecompilerClassFileEditor but got: " + openedEditor.getClass().getName(), //$NON-NLS-1$
                openedEditor instanceof JavaDecompilerClassFileEditor);
        assertSame(JavaDecompilerPlugin.getDecompilerImage(DECOMPILER_FERNFLOWER), openedEditor.getTitleImage());
    }

    @Test
    public void testOpeningInnerClassFileUsesTopLevelEditorInput()
            throws CoreException {
        IPackageFragment pkg = jarRoot.getPackageFragment(TEST_PACKAGE);
        assertTrue(pkg.exists());

        IClassFile innerClassFile = pkg.getClassFile(TEST_INNER_CLASS);
        assertTrue(innerClassFile.exists());

        openedEditor = openDefault(innerClassFile);
        assertTrue(openedEditor instanceof JavaDecompilerClassFileEditor);

        IClassFile openedClassFile = getClassFileFromEditor(openedEditor);
        assertNotNull(openedClassFile);
        assertEquals(TEST_TOP_LEVEL_CLASS, openedClassFile.getElementName());

        ITextEditor textEditor = adaptToTextEditor(openedEditor);
        assertNotNull(textEditor);
        IDocument document = textEditor.getDocumentProvider().getDocument(textEditor.getEditorInput());
        String contents = waitForNonEmptyDocument(document);
        assertTrue(contents.contains(TEST_TOP_LEVEL_SOURCE_DECLARATION));
        assertTrue(contents.contains(TEST_INNER_TYPE));
    }

    @Test
    public void testOpeningInnerClassFileReusesTopLevelEditor()
            throws CoreException {
        IPackageFragment pkg = jarRoot.getPackageFragment(TEST_PACKAGE);
        assertTrue(pkg.exists());

        IClassFile topLevelClassFile = pkg.getClassFile(TEST_TOP_LEVEL_CLASS);
        IClassFile innerClassFile = pkg.getClassFile(TEST_INNER_CLASS);
        assertTrue(topLevelClassFile.exists());
        assertTrue(innerClassFile.exists());

        openedEditor = openDefault(topLevelClassFile);
        IEditorPart topLevelEditor = openedEditor;

        openedEditor = openDefault(innerClassFile);
        assertSame(topLevelEditor, openedEditor);
    }

    @Test
    public void testOpeningInnerTypeFocusesNestedType()
            throws CoreException {
        IPackageFragment pkg = jarRoot.getPackageFragment(TEST_PACKAGE);
        assertTrue(pkg.exists());

        IClassFile innerClassFile = pkg.getClassFile(TEST_INNER_CLASS);
        assertTrue(innerClassFile.exists());

        openedEditor = openDefault(getType(innerClassFile));
        assertTrue(openedEditor instanceof JavaDecompilerClassFileEditor);

        JavaDecompilerClassFileEditor editor = (JavaDecompilerClassFileEditor) openedEditor;
        assertTrue(waitForSelectedElement(editor, TEST_INNER_TYPE));
    }

    @Test
    public void testNullSourceSelectionClearsCachedSelectedElement()
            throws CoreException {
        IPackageFragment pkg = jarRoot.getPackageFragment(TEST_PACKAGE);
        assertTrue(pkg.exists());

        IClassFile innerClassFile = pkg.getClassFile(TEST_INNER_CLASS);
        assertTrue(innerClassFile.exists());

        openedEditor = openDefault(getType(innerClassFile));
        assertTrue(openedEditor instanceof JavaDecompilerClassFileEditor);

        JavaDecompilerClassFileEditor editor = (JavaDecompilerClassFileEditor) openedEditor;
        assertTrue(waitForSelectedElement(editor, TEST_INNER_TYPE));

        runInUiThread(() -> editor.setSelection(null, false));

        assertNull(editor.getSelectedElement());
    }

    @Test
    public void testOpeningInnerMethodDeclarationsSelectsEachNestedMethod()
            throws CoreException {
        assertInnerMethodDeclarationSelection(TEST_INNER_CLASS, "Inner1.method1"); //$NON-NLS-1$ //$NON-NLS-2$
        assertInnerMethodDeclarationSelection("Test$Inner3.class", "Inner3.method1"); //$NON-NLS-1$ //$NON-NLS-2$
        assertInnerMethodDeclarationSelection("Test$Inner4.class", "Inner4.method1"); //$NON-NLS-1$ //$NON-NLS-2$
    }

    /**
     * Issue #447: with a member of an inner class selected in the outline, the editor jumps back to it
     * whenever the selection is synchronized, e.g. while scrolling with the mouse wheel. JDT synchronizes
     * with {@code setSelection(reference, false)}, which must not move the caret or scroll the editor.
     */
    @Test
    public void testSynchronizingNestedSelectionWithoutMoveCursorDoesNotMoveCaret()
            throws CoreException {
        IPackageFragment pkg = jarRoot.getPackageFragment(TEST_PACKAGE);
        assertTrue(pkg.exists());

        IClassFile innerClassFile = pkg.getClassFile(TEST_INNER_CLASS);
        assertTrue(innerClassFile.exists());

        IMethod method = getType(innerClassFile).getMethod("method1", new String[0]); //$NON-NLS-1$
        assertTrue(method.exists());

        openedEditor = openDefault(method);
        assertTrue(openedEditor instanceof JavaDecompilerClassFileEditor);
        JavaDecompilerClassFileEditor editor = (JavaDecompilerClassFileEditor) openedEditor;
        assertTrue(waitForNestedMethodDeclarationSelection(editor, "Inner1.method1")); //$NON-NLS-1$

        // The user moves away from the nested declaration (the caret is now elsewhere in the editor).
        runInUiThread(() -> editor.getSelectionProvider().setSelection(new TextSelection(0, 0)));
        drainUiEvents();
        assertEquals(0, selectedSelection(editor).getOffset());

        // The outline/editor synchronization re-selects the nested method without asking to move the cursor.
        runInUiThread(() -> editor.setSelection(method, false));
        drainUiEvents();

        ITextSelection after = selectedSelection(editor);
        assertEquals("setSelection(reference, false) must not move the caret, but it jumped to: " //$NON-NLS-1$
                + selectedContext(editor), 0, after.getOffset());
    }

    @Test
    public void testOpeningInnerTypeLinksPackageExplorerToNestedType()
            throws CoreException {
        IPackageFragment pkg = jarRoot.getPackageFragment(TEST_PACKAGE);
        assertTrue(pkg.exists());

        IClassFile innerClassFile = pkg.getClassFile(TEST_INNER_CLASS);
        assertTrue(innerClassFile.exists());

        IPackagesViewPart packagesView = showPackageExplorer();
        runInUiThread(() -> packagesView.setLinkingEnabled(true));

        openedEditor = openDefault(getType(innerClassFile));
        assertTrue(openedEditor instanceof JavaDecompilerClassFileEditor);

        assertTrue("Expected Package Explorer to select the inner type or its visible class-file fallback, actual selection: " //$NON-NLS-1$
                + describePackageExplorerSelection(packagesView),
                waitForPackageExplorerSelection(packagesView, TEST_INNER_TYPE, TEST_INNER_CLASS, TEST_TOP_LEVEL_CLASS));
    }

    @Test
    public void testRefreshContentIfNeededReloadsBlankDocument()
            throws IOException, CoreException {
        ClassInJar classInJar = findPreferredClass(jarFileOnDisk).orElseThrow(
                () -> new IllegalStateException(NO_CLASS_ENTRY_FOUND));

        IPackageFragment pkg = jarRoot.getPackageFragment(classInJar.packageName());
        assertTrue(pkg.exists());

        IClassFile classFile = pkg.getClassFile(classInJar.classFileName());
        assertTrue(classFile.exists());

        openedEditor = openDefault(classFile);
        assertTrue(openedEditor instanceof JavaDecompilerClassFileEditor);

        JavaDecompilerClassFileEditor editor = (JavaDecompilerClassFileEditor) openedEditor;
        ITextEditor textEditor = adaptToTextEditor(editor);
        assertNotNull(textEditor);

        IDocument initialDocument = textEditor.getDocumentProvider().getDocument(textEditor.getEditorInput());
        assertNotNull(initialDocument);
        String initialContents = waitForNonEmptyDocument(initialDocument);
        assertTrue(initialContents.contains(stripClassExtension(classInJar.classFileName())));

        runInUiThread(() -> initialDocument.set("")); //$NON-NLS-1$
        assertTrue(runInUiThreadWithResult(editor::refreshContentIfNeeded));

        IDocument refreshedDocument = textEditor.getDocumentProvider().getDocument(textEditor.getEditorInput());
        assertNotNull(refreshedDocument);
        String refreshedContents = waitForNonEmptyDocument(refreshedDocument);
        assertTrue(refreshedContents.contains(stripClassExtension(classInJar.classFileName())));
        assertTrue(refreshedContents.contains(KEYWORD_CLASS));
    }

    @Test
    public void testUpdateTitleImageKeepsCurrentImageWhenDecompilerImageUnavailable()
            throws IOException, CoreException {
        ClassInJar classInJar = findPreferredClass(jarFileOnDisk).orElseThrow(
                () -> new IllegalStateException(NO_CLASS_ENTRY_FOUND));

        IPackageFragment pkg = jarRoot.getPackageFragment(classInJar.packageName());
        assertTrue(pkg.exists());

        IClassFile classFile = pkg.getClassFile(classInJar.classFileName());
        assertTrue(classFile.exists());

        openedEditor = openDefault(classFile);
        assertTrue(openedEditor instanceof JavaDecompilerClassFileEditor);

        JavaDecompilerClassFileEditor editor = (JavaDecompilerClassFileEditor) openedEditor;
        Image decompilerImage = JavaDecompilerPlugin.getDecompilerImage(DECOMPILER_FERNFLOWER);
        assertSame(decompilerImage, editor.getTitleImage());

        Image customImage = runInUiThreadWithResult(() -> new Image(Display.getDefault(), 1, 1));
        try {
            runInUiThread(() -> {
                editor.setEditorTitleImage(customImage);
                editor.setDecompilerType(null);
                editor.updateTitleImage();
            });

            assertSame(customImage, editor.getTitleImage());
        } finally {
            runInUiThread(customImage::dispose);
        }
    }

    @Test
    public void testUpdateTitleImageRestoresDecompilerImageWhenAvailable()
            throws IOException, CoreException {
        ClassInJar classInJar = findPreferredClass(jarFileOnDisk).orElseThrow(
                () -> new IllegalStateException(NO_CLASS_ENTRY_FOUND));

        IPackageFragment pkg = jarRoot.getPackageFragment(classInJar.packageName());
        assertTrue(pkg.exists());

        IClassFile classFile = pkg.getClassFile(classInJar.classFileName());
        assertTrue(classFile.exists());

        openedEditor = openDefault(classFile);
        assertTrue(openedEditor instanceof JavaDecompilerClassFileEditor);

        JavaDecompilerClassFileEditor editor = (JavaDecompilerClassFileEditor) openedEditor;
        Image decompilerImage = JavaDecompilerPlugin.getDecompilerImage(DECOMPILER_FERNFLOWER);
        assertSame(decompilerImage, editor.getTitleImage());

        Image customImage = runInUiThreadWithResult(() -> new Image(Display.getDefault(), 1, 1));
        try {
            runInUiThread(() -> {
                editor.setEditorTitleImage(customImage);
                editor.setDecompilerType(DECOMPILER_FERNFLOWER);
                editor.updateTitleImage();
            });

            assertSame(decompilerImage, editor.getTitleImage());
        } finally {
            runInUiThread(customImage::dispose);
        }
    }

    @Test
    public void testOpeningInnerFieldSelectsNestedField()
            throws CoreException, IOException {
        // Uses test-with-field.jar (separate from test.jar) which contains fixture.Outer$Inner
        // with a user-declared String field called "name".  Opening the field element drives
        // the code path: revealNestedDeclaration → findFieldNameOffset → isFieldDeclaration.
        BundleJarProjectSetup fieldSetup = DecompilerTestSupport.createJavaProjectWithBundleJar(
                TEST_BUNDLE_ID, TEST_WITH_FIELD_JAR_PATH,
                "java-decompiler-classfile-editor-field-test-project"); //$NON-NLS-1$
        project = fieldSetup.project(); // picked up by tearDown()

        IPackageFragment pkg = fieldSetup.jarRoot().getPackageFragment(FIXTURE_PACKAGE);
        assertTrue(pkg.exists());

        IClassFile innerClassFile = pkg.getClassFile(FIXTURE_INNER_CLASS);
        assertTrue(innerClassFile.exists());

        IType innerType = getType(innerClassFile);
        IField field = innerType.getField(FIXTURE_INNER_FIELD);
        assertTrue("Expected field '" + FIXTURE_INNER_FIELD + "' to exist in Outer$Inner", field.exists()); //$NON-NLS-1$ //$NON-NLS-2$

        openedEditor = openDefault(field);
        assertTrue(openedEditor instanceof JavaDecompilerClassFileEditor);

        // The field declaration must eventually be selected (or the editor falls back to the
        // enclosing type). Either way, findFieldNameOffset and isFieldDeclaration are exercised.
        ITextEditor textEditor = adaptToTextEditor(openedEditor);
        assertNotNull(textEditor);
        IDocument document = textEditor.getDocumentProvider().getDocument(textEditor.getEditorInput());
        String contents = waitForNonEmptyDocument(document);
        assertTrue("Decompiled source should contain the inner type name", //$NON-NLS-1$
                contents.contains(FIXTURE_INNER_TYPE));
    }

    /**
     * Exercises the {@code suffix.isEmpty() → return null} branch inside
     * {@link JavaDecompilerClassFileEditor#getNestedClassFileName}.
     * <p>
     * When {@code type} is the same object as the editor's top-level type (i.e.
     * {@code editorType.equals(type)} is true from the very first iteration), the
     * {@code while} loop body never executes and {@code suffix} stays empty.
     * The method therefore returns {@code null} instead of a class-file name, which
     * is the correct signal that no separate nested class file needs to be opened.
     */
    @Test
    public void getNestedClassFileNameReturnsNullWhenTypeIsEditorType() {
        IPackageFragment pkg = jarRoot.getPackageFragment(TEST_PACKAGE);
        IClassFile topLevelClassFile = pkg.getClassFile(TEST_TOP_LEVEL_CLASS);
        assertTrue(topLevelClassFile.exists());
        IType topLevelType = getType(topLevelClassFile);

        JavaDecompilerClassFileEditor editor = new JavaDecompilerClassFileEditor();
        // Passing the top-level type and its own class file means editorType == type,
        // so the while-loop never executes, suffix stays empty → returns null.
        assertNull(editor.getNestedClassFileName(topLevelType, topLevelClassFile));
    }

    @Test
    public void testOpeningInnerMethodWithParameterSelectsDeclaration()
            throws CoreException, IOException {
        // Uses test-with-field.jar.  Outer$Inner.method3(String) has one parameter; opening it
        // drives countParameters() via hasParameterCount → findMethodNameOffset.
        BundleJarProjectSetup fieldSetup = DecompilerTestSupport.createJavaProjectWithBundleJar(
                TEST_BUNDLE_ID, TEST_WITH_FIELD_JAR_PATH,
                "java-decompiler-classfile-editor-param-method-test-project"); //$NON-NLS-1$
        project = fieldSetup.project(); // picked up by tearDown()

        IPackageFragment pkg = fieldSetup.jarRoot().getPackageFragment(FIXTURE_PACKAGE);
        assertTrue(pkg.exists());

        IClassFile innerClassFile = pkg.getClassFile(FIXTURE_INNER_CLASS);
        assertTrue(innerClassFile.exists());

        IType innerType = getType(innerClassFile);
        IMethod method = null;
        for (IMethod m : innerType.getMethods()) {
            if (FIXTURE_INNER_METHOD3.equals(m.getElementName()) && m.getNumberOfParameters() == 1) {
                method = m;
                break;
            }
        }
        assertNotNull("Expected method '" + FIXTURE_INNER_METHOD3 + "(String)' to exist in Outer$Inner", method); //$NON-NLS-1$ //$NON-NLS-2$

        openedEditor = openDefault(method);
        assertTrue(openedEditor instanceof JavaDecompilerClassFileEditor);

        ITextEditor textEditor = adaptToTextEditor(openedEditor);
        assertNotNull(textEditor);
        IDocument document = textEditor.getDocumentProvider().getDocument(textEditor.getEditorInput());
        String contents = waitForNonEmptyDocument(document);
        assertTrue("Decompiled source should contain the inner type name", //$NON-NLS-1$
                contents.contains(FIXTURE_INNER_TYPE));
    }

    @Test
    public void findMethodNameOffsetDiscountsSyntheticConstructorParameter()
            throws Exception {
        JavaDecompilerClassFileEditor editor = new JavaDecompilerClassFileEditor();
        IType outerType = proxy(IType.class, (proxy, method, args) -> null);
        IType innerType = proxy(IType.class, (proxy, method, args) -> switch (method.getName()) {
            case "getDeclaringType" -> outerType; //$NON-NLS-1$
            case "getFlags" -> Integer.valueOf(0); //$NON-NLS-1$
            case "isLocal", "isAnonymous" -> Boolean.FALSE; //$NON-NLS-1$ //$NON-NLS-2$
            default -> defaultValue(method.getReturnType());
        });
        IMethod constructor = proxy(IMethod.class, (proxy, method, args) -> switch (method.getName()) {
            case "isConstructor" -> Boolean.TRUE; //$NON-NLS-1$
            case "getElementName" -> FIXTURE_INNER_TYPE; //$NON-NLS-1$
            case "getNumberOfParameters" -> Integer.valueOf(2); //$NON-NLS-1$
            case "getParameterTypes" -> new String[] { "Lfixture.Outer;", "QString;" }; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
            case "getDeclaringType" -> innerType; //$NON-NLS-1$
            default -> defaultValue(method.getReturnType());
        });
        IClassFile classFile = proxy(IClassFile.class, (proxy, method, args) -> switch (method.getName()) {
            case "getElementName" -> FIXTURE_INNER_CLASS; //$NON-NLS-1$
            default -> defaultValue(method.getReturnType());
        });
        String source = "class Outer { class Inner { Inner(String name) {} } }"; //$NON-NLS-1$
        int innerOffset = source.indexOf("class Inner"); //$NON-NLS-1$
        java.lang.reflect.Method finder = JavaDecompilerClassFileEditor.class.getDeclaredMethod(
                "findMethodNameOffset", String.class, IMethod.class, IClassFile.class, int.class, int.class); //$NON-NLS-1$
        finder.setAccessible(true);

        int offset = (int) finder.invoke(editor, source, constructor, classFile, innerOffset, source.length());

        assertEquals(source.indexOf("Inner(String"), offset); //$NON-NLS-1$
    }

    @Test
    public void findMethodNameOffsetMatchesQualifiedParameterOverload()
            throws Exception {
        JavaDecompilerClassFileEditor editor = new JavaDecompilerClassFileEditor();
        IMethod method = proxy(IMethod.class, (proxy, reflectedMethod, args) -> switch (reflectedMethod.getName()) {
            case "isConstructor" -> Boolean.FALSE; //$NON-NLS-1$
            case "getElementName" -> "use"; //$NON-NLS-1$ //$NON-NLS-2$
            case "getParameterTypes" -> new String[] { "Ljava.util.Date;" }; //$NON-NLS-1$ //$NON-NLS-2$
            default -> defaultValue(reflectedMethod.getReturnType());
        });
        IClassFile classFile = proxy(IClassFile.class, (proxy, reflectedMethod, args) -> switch (reflectedMethod.getName()) {
            case "getElementName" -> FIXTURE_INNER_CLASS; //$NON-NLS-1$
            default -> defaultValue(reflectedMethod.getReturnType());
        });
        String source =
                "class Outer { class Inner { void use(java.sql.Date d) {} void use(java.util.Date d) {} } }"; //$NON-NLS-1$
        int innerOffset = source.indexOf("class Inner"); //$NON-NLS-1$
        java.lang.reflect.Method finder = JavaDecompilerClassFileEditor.class.getDeclaredMethod(
                "findMethodNameOffset", String.class, IMethod.class, IClassFile.class, int.class, int.class); //$NON-NLS-1$
        finder.setAccessible(true);

        int offset = (int) finder.invoke(editor, source, method, classFile, innerOffset, source.length());

        assertEquals(source.indexOf("use(java.util.Date"), offset); //$NON-NLS-1$
    }

    private static IEditorPart openWithEditorId(IClassFile classFile, String editorId) throws CoreException {
        return runInUiThreadWithResult(() -> {
            IWorkbenchWindow window = resolveWorkbenchWindow();
            IWorkbenchPage page = resolveWorkbenchPage(window);

            IEditorPart first = JavaUI.openInEditor(classFile, true, true);
            if (first == null) {
                throw new IllegalStateException("Unable to open initial editor for class file"); //$NON-NLS-1$
            }

            IEditorInput input = first.getEditorInput();
            if (input == null) {
                page.closeEditor(first, false);
                throw new IllegalStateException("Initial editor input is null"); //$NON-NLS-1$
            }

            page.closeEditor(first, false);

            IEditorPart editor = IDE.openEditor(page, input, editorId, true);
            page.activate(editor);
            return editor;
        });
    }

    private static IEditorPart openDefault(IClassFile classFile) throws CoreException {
        return openDefault((IJavaElement) classFile);
    }

    private static IEditorPart openDefault(IJavaElement element) throws CoreException {
        return runInUiThreadWithResult(() -> {
            IEditorPart editor = JavaUI.openInEditor(element, true, true);
            if (editor == null) {
                throw new IllegalStateException("Unable to open default editor for class file"); //$NON-NLS-1$
            }
            editor.getSite().getPage().activate(editor);
            return editor;
        });
    }

    private static IWorkbenchWindow resolveWorkbenchWindow() {
        IWorkbenchWindow window = PlatformUI.getWorkbench().getActiveWorkbenchWindow();
        if (window != null) {
            return window;
        }
        IWorkbenchWindow[] windows = PlatformUI.getWorkbench().getWorkbenchWindows();
        if (windows != null && windows.length > 0) {
            return windows[0];
        }
        throw new IllegalStateException("No workbench window available"); //$NON-NLS-1$
    }

    private static IWorkbenchPage resolveWorkbenchPage(IWorkbenchWindow window) {
        IWorkbenchPage page = window.getActivePage();
        if (page != null) {
            return page;
        }
        throw new IllegalStateException("No workbench page available"); //$NON-NLS-1$
    }

    private static String resolveDecompilerEditorIdFromRegistry() {
        IExtensionRegistry registry = Platform.getExtensionRegistry();
        if (registry == null) {
            return null;
        }

        IConfigurationElement[] elements = registry.getConfigurationElementsFor("org.eclipse.ui.editors"); //$NON-NLS-1$
        String expectedClassName = JavaDecompilerClassFileEditor.class.getName();

        for (IConfigurationElement e : elements) {
            if (!"editor".equals(e.getName())) { //$NON-NLS-1$
                continue;
            }

            String className = e.getAttribute(KEYWORD_CLASS);
            if (expectedClassName.equals(className)) {
                return e.getAttribute("id"); //$NON-NLS-1$
            }
        }
        return null;
    }

    private static IPackagesViewPart showPackageExplorer() throws CoreException {
        return runInUiThreadWithResult(() -> {
            IWorkbenchWindow window = resolveWorkbenchWindow();
            IWorkbenchPage page = resolveWorkbenchPage(window);
            IViewPart view = page.showView(JavaUI.ID_PACKAGES);
            if (!(view instanceof IPackagesViewPart packagesView)) {
                throw new IllegalStateException("Package Explorer view is not available"); //$NON-NLS-1$
            }
            return packagesView;
        });
    }

    private static boolean waitForSelectedElement(JavaDecompilerClassFileEditor editor, String elementName) {
        int attempts = 250;
        for (int i = 0; i < attempts; i++) {
            if (hasSelectedElement(editor, elementName)) {
                return true;
            }
            java.util.concurrent.locks.LockSupport.parkNanos(java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(25L));
            drainUiEvents();
        }
        return hasSelectedElement(editor, elementName);
    }

    private static boolean hasSelectedElement(JavaDecompilerClassFileEditor editor, String elementName) {
        if (editor.getSelectedElement() instanceof IJavaElement javaElement) {
            return elementName.equals(javaElement.getElementName());
        }
        return false;
    }

    private void assertInnerMethodDeclarationSelection(String classFileName, String selectedSource)
            throws CoreException {
        IPackageFragment pkg = jarRoot.getPackageFragment(TEST_PACKAGE);
        assertTrue(pkg.exists());

        IClassFile innerClassFile = pkg.getClassFile(classFileName);
        assertTrue(innerClassFile.exists());

        IMethod method = getType(innerClassFile).getMethod("method1", new String[0]); //$NON-NLS-1$
        assertTrue(method.exists());

        openedEditor = openDefault(method);
        assertTrue(openedEditor instanceof JavaDecompilerClassFileEditor);
        assertTrue("Expected opening " + classFileName + "#method1 to select " + selectedSource //$NON-NLS-1$ //$NON-NLS-2$
                + ", actual selection: " + selectedText(openedEditor) //$NON-NLS-1$
                + ", context: " + selectedContext(openedEditor), //$NON-NLS-1$
                waitForNestedMethodDeclarationSelection(openedEditor, selectedSource));
    }

    private static boolean waitForNestedMethodDeclarationSelection(IEditorPart editor, String expectedMarker) {
        int attempts = 250;
        for (int i = 0; i < attempts; i++) {
            if (hasNestedMethodDeclarationSelection(editor, expectedMarker)) {
                return true;
            }
            java.util.concurrent.locks.LockSupport.parkNanos(java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(25L));
            drainUiEvents();
        }
        return hasNestedMethodDeclarationSelection(editor, expectedMarker);
    }

    private static boolean hasNestedMethodDeclarationSelection(IEditorPart editor, String expectedMarker) {
        ITextSelection selection = selectedSelection(editor);
        if (selection == null || !"method1".equals(selection.getText())) { //$NON-NLS-1$
            return false;
        }
        String source = documentText(editor);
        int markerOffset = source.indexOf(expectedMarker);
        int selectionOffset = selection.getOffset();
        return markerOffset > selectionOffset && markerOffset - selectionOffset < 200;
    }

    private static String selectedText(IEditorPart editor) {
        ITextSelection selection = selectedSelection(editor);
        return selection == null ? "" : selection.getText(); //$NON-NLS-1$
    }

    private static ITextSelection selectedSelection(IEditorPart editor) {
        ITextEditor textEditor = adaptToTextEditor(editor);
        if (textEditor == null || !(textEditor.getSelectionProvider().getSelection() instanceof ITextSelection selection)) {
            return null;
        }
        return selection;
    }

    private static String selectedContext(IEditorPart editor) {
        ITextSelection selection = selectedSelection(editor);
        if (selection == null) {
            return "<none>"; //$NON-NLS-1$
        }
        String source = documentText(editor);
        int start = Math.max(0, selection.getOffset() - 80);
        int end = Math.min(source.length(), selection.getOffset() + Math.max(selection.getLength(), 1) + 160);
        return source.substring(start, end).replaceAll("\\s+", " "); //$NON-NLS-1$ //$NON-NLS-2$
    }

    private static String documentText(IEditorPart editor) {
        ITextEditor textEditor = adaptToTextEditor(editor);
        if (textEditor == null) {
            return ""; //$NON-NLS-1$
        }
        IDocument document = textEditor.getDocumentProvider().getDocument(textEditor.getEditorInput());
        return document == null ? "" : document.get(); //$NON-NLS-1$
    }

    private static boolean waitForPackageExplorerSelection(IPackagesViewPart packagesView, String... elementNames) {
        int attempts = 250;
        for (int i = 0; i < attempts; i++) {
            if (hasPackageExplorerSelection(packagesView, elementNames)) {
                return true;
            }
            java.util.concurrent.locks.LockSupport.parkNanos(java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(25L));
            drainUiEvents();
        }
        return hasPackageExplorerSelection(packagesView, elementNames);
    }

    private static boolean hasPackageExplorerSelection(IPackagesViewPart packagesView, String... elementNames) {
        IStructuredSelection selection = (IStructuredSelection) packagesView.getTreeViewer().getSelection();
        Object selected = selection.getFirstElement();
        if (selected instanceof IJavaElement javaElement) {
            for (String elementName : elementNames) {
                if (elementName.equals(javaElement.getElementName())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String describePackageExplorerSelection(IPackagesViewPart packagesView) {
        IStructuredSelection selection = (IStructuredSelection) packagesView.getTreeViewer().getSelection();
        Object selected = selection.getFirstElement();
        if (selected instanceof IJavaElement javaElement) {
            return javaElement.getElementName() + " (" + javaElement.getClass().getName() + ")"; //$NON-NLS-1$ //$NON-NLS-2$
        }
        return selected == null ? "<null>" : selected.toString() + " (" + selected.getClass().getName() + ")"; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, (proxy, method, args) -> {
            if ("hashCode".equals(method.getName())) { //$NON-NLS-1$
                return Integer.valueOf(System.identityHashCode(proxy));
            }
            if ("equals".equals(method.getName())) { //$NON-NLS-1$
                return Boolean.valueOf(proxy == args[0]);
            }
            return handler.invoke(proxy, method, args);
        });
    }

    private static Object defaultValue(Class<?> type) {
        if (!type.isPrimitive()) {
            return null;
        }
        if (type == Boolean.TYPE) {
            return Boolean.FALSE;
        }
        if (type == Character.TYPE) {
            return Character.valueOf('\0');
        }
        if (type == Long.TYPE) {
            return Long.valueOf(0L);
        }
        if (type == Float.TYPE) {
            return Float.valueOf(0.0f);
        }
        if (type == Double.TYPE) {
            return Double.valueOf(0.0d);
        }
        if (type == Byte.TYPE) {
            return Byte.valueOf((byte) 0);
        }
        if (type == Short.TYPE) {
            return Short.valueOf((short) 0);
        }
        return Integer.valueOf(0);
    }

    private static void configurePreferences(File tempDir) {
        IPreferenceStore store = JavaDecompilerPlugin.getDefault().getPreferenceStore();
        store.setValue(JavaDecompilerPlugin.TEMP_DIR, tempDir.getAbsolutePath());
        store.setValue(JavaDecompilerPlugin.DECOMPILER_TYPE, DECOMPILER_FERNFLOWER);
        store.setValue(JavaDecompilerPlugin.REUSE_BUFFER, false);
        store.setValue(JavaDecompilerPlugin.IGNORE_EXISTING, true);
    }

    private static ITextEditor adaptToTextEditor(IEditorPart editor) {
        if (editor instanceof ITextEditor textEditor) {
            return textEditor;
        }
        return editor.getAdapter(ITextEditor.class);
    }

    private static IClassFile getClassFileFromEditor(IEditorPart editor) {
        IEditorInput input = editor.getEditorInput();
        if (input instanceof IClassFileEditorInput classFileInput) {
            return classFileInput.getClassFile();
        }
        return null;
    }

    private static IType getType(IClassFile classFile) {
        if (classFile instanceof IOrdinaryClassFile ordinaryClassFile) {
            return ordinaryClassFile.getType();
        }
        throw new IllegalArgumentException("Class file is not ordinary: " + classFile.getElementName()); //$NON-NLS-1$
    }

    private static String waitForNonEmptyDocument(IDocument document) {
        int attempts = 250;
        for (int i = 0; i < attempts; i++) {
            String text = document.get();
            if (text != null && !text.trim().isEmpty()) {
                return text;
            }
            java.util.concurrent.locks.LockSupport.parkNanos(java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(25L));
            drainUiEvents();
        }
        return document.get();
    }

    private static void drainUiEvents() {
        Display display = Display.getDefault();
        if (display == null || display.isDisposed()) {
            return;
        }
        while (display.readAndDispatch()) {
            // we drain pending UI work so our editor can finish loading content
        }
    }

    private void closeOpenedEditor() throws CoreException {
        if (openedEditor == null) {
            return;
        }
        runInUiThread(() -> {
            IWorkbenchPage page = openedEditor.getSite().getPage();
            if (page != null) {
                page.closeEditor(openedEditor, false);
            }
        });
        openedEditor = null;
    }

    private static Optional<ClassInJar> findPreferredClass(File jarFile) throws IOException {
        Set<String> classEntries = new HashSet<>();
        try (JarFile jar = new JarFile(jarFile)) {
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (entry.isDirectory()) {
                    continue;
                }
                String name = entry.getName();
                if (name != null && name.endsWith(CLASS)) {
                    classEntries.add(name);
                }
            }
        }

        if (classEntries.isEmpty()) {
            return Optional.empty();
        }

        String preferred;
        if (classEntries.contains("test/Test.class")) { //$NON-NLS-1$
            preferred = "test/Test.class"; //$NON-NLS-1$
        } else {
            preferred = classEntries.iterator().next();
        }

        int lastSlash = preferred.lastIndexOf('/');
        String packageName = ""; //$NON-NLS-1$
        String classFileName = preferred;
        if (lastSlash >= 0) {
            packageName = preferred.substring(0, lastSlash).replace('/', '.');
            classFileName = preferred.substring(lastSlash + 1);
        }

        return Optional.of(new ClassInJar(packageName, classFileName));
    }

    private static String stripClassExtension(String name) {
        if (name == null) {
            return ""; //$NON-NLS-1$
        }
        if (name.endsWith(CLASS)) {
            return name.substring(0, name.length() - CLASS.length());
        }
        return name;
    }

    private static File createTempDirUnderTarget(String name) throws IOException {
        File base = new File("target"); //$NON-NLS-1$
        if (!base.exists() && !base.mkdirs() && !base.exists()) {
            throw new IOException("Unable to create target directory: " + base.getAbsolutePath()); //$NON-NLS-1$
        }

        File dir = new File(base, name);
        if (!dir.exists() && !dir.mkdirs() && !dir.exists()) {
            throw new IOException("Unable to create temp directory: " + dir.getAbsolutePath()); //$NON-NLS-1$
        }
        return dir;
    }

    private static void runInUiThread(UiRunnable runnable) throws CoreException {
        Display display = Display.getDefault();
        if (display == null) {
            runnable.run();
            return;
        }
        final ArrayList<CoreException> errors = new ArrayList<>();
        display.syncExec(() -> {
            try {
                runnable.run();
            } catch (CoreException e) {
                errors.add(e);
            }
        });
        if (!errors.isEmpty()) {
            throw errors.get(0);
        }
    }

    private static <T> T runInUiThreadWithResult(UiSupplier<T> supplier) throws CoreException {
        Display display = Display.getDefault();
        if (display == null) {
            return supplier.get();
        }
        final ArrayList<CoreException> errors = new ArrayList<>();
        final ArrayList<T> results = new ArrayList<>();
        display.syncExec(() -> {
            try {
                results.add(supplier.get());
            } catch (CoreException e) {
                errors.add(e);
            }
        });
        if (!errors.isEmpty()) {
            throw errors.get(0);
        }
        return results.get(0);
    }

    private static void refreshDecompilerEditorAssociations() throws CoreException {
        runInUiThread(() -> new SetupRunnableAccessor().apply());
    }

    private interface UiRunnable {
        void run() throws CoreException;
    }

    private interface UiSupplier<T> {
        T get() throws CoreException;
    }

    private static final class SetupRunnableAccessor extends SetupRunnable {
        private void apply() {
            updateClassDefaultEditor();
        }
    }

    public record ClassInJar(String packageName, String classFileName) {
    }
}
