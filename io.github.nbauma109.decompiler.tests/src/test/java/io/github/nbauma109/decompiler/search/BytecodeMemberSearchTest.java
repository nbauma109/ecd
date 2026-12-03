/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.search;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.apache.commons.io.FileUtils;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.jdt.core.IField;
import org.eclipse.jdt.core.IJavaElement;
import org.eclipse.jdt.core.IMember;
import org.eclipse.jdt.core.IMethod;
import org.eclipse.jdt.core.IType;
import org.eclipse.jdt.core.search.IJavaSearchConstants;
import org.eclipse.jdt.core.search.IJavaSearchScope;
import org.eclipse.jdt.core.search.SearchEngine;
import org.eclipse.jdt.internal.corext.callhierarchy.MethodWrapper;
import org.eclipse.jdt.internal.ui.callhierarchy.CallHierarchyViewPart;
import org.eclipse.jdt.internal.ui.javaeditor.EditorUtility;
import org.eclipse.jdt.internal.ui.javaeditor.JavaEditor;
import org.eclipse.jdt.ui.search.ElementQuerySpecification;
import org.eclipse.jdt.ui.search.QuerySpecification;
import org.eclipse.jface.text.TextSelection;
import org.eclipse.jface.viewers.TreeViewer;
import org.eclipse.search.ui.text.Match;
import org.eclipse.swt.widgets.Display;
import org.eclipse.ui.IViewPart;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.IWorkbenchWindow;
import org.eclipse.ui.PlatformUI;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import io.github.nbauma109.decompiler.JavaDecompilerPlugin;
import io.github.nbauma109.decompiler.actions.FindBytecodeReferencesAction;
import io.github.nbauma109.decompiler.actions.OpenBytecodeCallHierarchyAction;
import io.github.nbauma109.decompiler.search.BytecodeMemberLookup.Identifier;
import io.github.nbauma109.decompiler.search.BytecodeMemberLookup.MemberRef;
import io.github.nbauma109.decompiler.testutil.DecompilerTestSupport;
import io.github.nbauma109.decompiler.testutil.DecompilerTestSupport.BundleJarProjectSetup;
import io.github.nbauma109.decompiler.util.ReflectionUtils;

@SuppressWarnings("restriction")
public class BytecodeMemberSearchTest {

    private static final String HELP = "help"; //$NON-NLS-1$

    private File tempDir;
    private BundleJarProjectSetup setup;

    @Before
    public void setUp() throws Exception {
        tempDir = DecompilerTestSupport.createTargetTempDir("bytecode-member-search"); //$NON-NLS-1$
        File jar = new File(tempDir, "members.jar"); //$NON-NLS-1$
        try (JarOutputStream output = new JarOutputStream(new FileOutputStream(jar))) {
            add(output, "pkg/Base", baseClass()); //$NON-NLS-1$
            add(output, "pkg/Sub", emptyClass("pkg/Sub", "pkg/Base")); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
            add(output, "pkg/User", userClass()); //$NON-NLS-1$
            add(output, "pkg/User$Inner", innerClass()); //$NON-NLS-1$
        }
        setup = DecompilerTestSupport.createJavaProjectWithJar(jar, "bytecode-member-search-test-project"); //$NON-NLS-1$
        BytecodeSearchIndex.getDefault().stop();
        BytecodeSearchIndex.getDefault().start();
    }

    @After
    public void tearDown() throws Exception {
        if (setup != null) {
            setup.project().delete(true, true, new NullProgressMonitor());
        }
        FileUtils.deleteQuietly(tempDir);
    }

    @Test
    public void memberReferenceSearchIgnoresTheReceiverType() throws Exception {
        IMethod help = baseHelp();

        assertEquals(0, search(new ElementQuerySpecification(help, IJavaSearchConstants.REFERENCES, scope(), "strict")) //$NON-NLS-1$
                .size());
        assertEquals(1, search(new MemberReferenceQuerySpecification(help, IJavaSearchConstants.REFERENCES, scope(),
                "by name and descriptor")).size()); //$NON-NLS-1$
    }

    @Test
    public void memberNameSearchHonoursDescriptors() throws Exception {
        assertEquals(1, search(new MemberNameQuerySpecification(HELP, true, Set.of("()V"), scope(), "exact")) //$NON-NLS-1$ //$NON-NLS-2$
                .size());
        assertEquals(2, search(new MemberNameQuerySpecification(HELP, true, Set.of("()V", "(I)V"), scope(), "both")) //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                .size());
    }

    @Test
    public void callHierarchyIncludesCallersFromTheBytecodeIndex() throws Exception {
        MethodWrapper root = BytecodeCallHierarchy.createRoots(new IMember[] { baseHelp() },
                IJavaSearchConstants.REFERENCES)[0];

        MethodWrapper[] calls = inBackground(() -> root.getCalls(new NullProgressMonitor()));

        List<String> callers = new ArrayList<>();
        for (MethodWrapper call : calls) {
            assertTrue(call instanceof BytecodeCallerMethodWrapper);
            callers.add(call.getMember().getElementName());
        }
        assertTrue(callers.toString(), callers.contains("useNoArgument")); //$NON-NLS-1$
        assertTrue(callers.toString(), !callers.contains("useArgument")); //$NON-NLS-1$
    }

    @Test
    public void callHierarchyViewIsRootedOnTheBytecodeAwareWrapper() {
        IWorkbenchWindow window = PlatformUI.getWorkbench().getWorkbenchWindows()[0];

        CallHierarchyViewPart view = BytecodeCallHierarchy.open(new IMember[] { baseHelp() }, window);
        try {
            MethodWrapper[] roots = (MethodWrapper[]) ReflectionUtils.getFieldValue(view, "fCallerRoots"); //$NON-NLS-1$
            assertEquals(1, roots.length);
            assertTrue(roots[0] instanceof BytecodeCallerMethodWrapper);
            TreeViewer viewer = (TreeViewer) ReflectionUtils.getFieldValue(view, "fCallHierarchyViewer"); //$NON-NLS-1$
            assertSame(roots[0], viewer.getTree().getItem(0).getData());
        } finally {
            window.getActivePage().hideView(view);
        }
    }

    @Test
    public void lookupReadsMembersFromBytecodeAndResolvesThem() {
        List<MemberRef> references = BytecodeMemberLookup.find(
                setup.jarRoot().getPackageFragment("pkg").getOrdinaryClassFile("User.class"), //$NON-NLS-1$ //$NON-NLS-2$
                new Identifier(HELP, true));

        assertEquals(2, references.size());
        IMember[] members = BytecodeMemberLookup.resolve(setup.javaProject(), references);
        assertEquals(2, members.length);
        assertEquals("Base", ((IType) members[0].getParent()).getElementName()); //$NON-NLS-1$
    }

    @Test
    public void lookupSeparatesFieldsFromMethods() {
        Set<MemberRef> found = new LinkedHashSet<>();
        BytecodeMemberLookup.collect(userClass(), new Identifier("count", false), found); //$NON-NLS-1$

        assertArrayEquals(new Object[] { new MemberRef(false, "pkg/Sub", "count", "I") }, found.toArray()); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
    }

    @Test
    public void identifierAtTellsMethodUsesFromOthers() {
        assertEquals(new Identifier(HELP, true), BytecodeMemberLookup.identifierAt("a.help ()", 3, 0)); //$NON-NLS-1$
        assertEquals(new Identifier(HELP, true), BytecodeMemberLookup.identifierAt("A::help", 3, 4)); //$NON-NLS-1$
        assertEquals(new Identifier(HELP, false), BytecodeMemberLookup.identifierAt("a.help;", 6, 0)); //$NON-NLS-1$
        assertNull(BytecodeMemberLookup.identifierAt("a + b", 2, 0)); //$NON-NLS-1$
        assertNull(BytecodeMemberLookup.identifierAt("a.help", 0, 4)); //$NON-NLS-1$
    }

    @Test
    public void callHierarchyOfAFieldKeepsItsSearchMode() throws Exception {
        IField count = baseType().getField("count"); //$NON-NLS-1$
        MethodWrapper root = BytecodeCallHierarchy.createRoots(new IMember[] { count },
                IJavaSearchConstants.READ_ACCESSES)[0];

        MethodWrapper[] calls = inBackground(() -> root.getCalls(new NullProgressMonitor()));

        assertEquals(IJavaSearchConstants.READ_ACCESSES, root.getFieldSearchMode());
        assertEquals(1, calls.length);
        assertEquals("useNoArgument", calls[0].getMember().getElementName()); //$NON-NLS-1$
    }

    @Test
    public void lookupSearchesNestedClasses() {
        List<MemberRef> references = BytecodeMemberLookup.find(
                setup.jarRoot().getPackageFragment("pkg").getOrdinaryClassFile("User.class"), //$NON-NLS-1$ //$NON-NLS-2$
                new Identifier("nested", true)); //$NON-NLS-1$

        assertEquals(List.of(new MemberRef(true, "pkg/Missing", "nested", "()V")), references); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        assertTrue(BytecodeMemberLookup.find(null, new Identifier(HELP, true)).isEmpty());
    }

    @Test
    public void lookupResolvesInheritedMembersAndLeavesUnknownOnesOut() {
        List<MemberRef> references = List.of(new MemberRef(true, "pkg/Sub", HELP, "()V"), //$NON-NLS-1$ //$NON-NLS-2$
                new MemberRef(false, "pkg/Sub", "count", "I"), //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                new MemberRef(true, "pkg/Sub", "absent", "()V"), //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                new MemberRef(true, "pkg/Missing", HELP, "()V")); //$NON-NLS-1$ //$NON-NLS-2$

        IMember[] members = BytecodeMemberLookup.resolve(setup.javaProject(), references);

        assertArrayEquals(new Object[] { baseHelp(), baseType().getField("count") }, members); //$NON-NLS-1$
        assertEquals(0, BytecodeMemberLookup.resolve(null, references).length);
    }

    @Test
    public void lookupReadsMethodHandles() {
        Set<MemberRef> methods = new LinkedHashSet<>();
        BytecodeMemberLookup.collect(handleClass(), new Identifier(HELP, true), methods);
        Set<MemberRef> fields = new LinkedHashSet<>();
        BytecodeMemberLookup.collect(handleClass(), new Identifier("count", false), fields); //$NON-NLS-1$

        assertEquals(Set.of(new MemberRef(true, "pkg/Base", HELP, "()V")), methods); //$NON-NLS-1$ //$NON-NLS-2$
        assertEquals(Set.of(new MemberRef(false, "pkg/Base", "count", "I")), fields); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
    }

    @Test
    public void editorActionsFallBackToBytecodeNamesAndOpenTheHierarchy() throws Exception {
        IWorkbenchPage page = PlatformUI.getWorkbench().getWorkbenchWindows()[0].getActivePage();
        JavaEditor editor = (JavaEditor) page.openEditor(
                EditorUtility.getEditorInput(
                        setup.jarRoot().getPackageFragment("pkg").getOrdinaryClassFile("User.class")), //$NON-NLS-1$ //$NON-NLS-2$
                JavaDecompilerPlugin.EDITOR_ID);
        try {
            String source = editor.getDocumentProvider().getDocument(editor.getEditorInput()).get();
            int unresolved = source.indexOf("gone("); //$NON-NLS-1$
            assertTrue(source, unresolved >= 0);
            List<QuerySpecification> queries = new ArrayList<>();
            FindBytecodeReferencesAction references = new FindBytecodeReferencesAction(editor) {
                @Override
                protected void runQuery(QuerySpecification specification) {
                    queries.add(specification);
                }
            };

            references.run(new TextSelection(unresolved, 0));

            assertEquals(Set.of("()V"), ((MemberNameQuerySpecification) queries.get(0)).getDescriptors()); //$NON-NLS-1$

            int resolved = source.indexOf(HELP + "()"); //$NON-NLS-1$
            assertTrue(source, resolved >= 0);
            new OpenBytecodeCallHierarchyAction(editor).run(new TextSelection(resolved, 0));
            IViewPart hierarchy = page.findView("org.eclipse.jdt.callhierarchy.view"); //$NON-NLS-1$
            assertNotNull(hierarchy);
            page.hideView(hierarchy);

            new FindBytecodeReferencesAction(editor).run(baseHelp());
        } finally {
            page.closeEditor(editor, false);
        }
    }

    @Test
    public void declarationsAndBlankSpaceResolveInReopenedClassFiles() throws Exception {
        IWorkbenchPage page = PlatformUI.getWorkbench().getWorkbenchWindows()[0].getActivePage();
        // opening, searching and closing these classes first leaves JDT without their source ranges
        JavaEditor first = openEditor(page, "Base.class"); //$NON-NLS-1$
        MethodWrapper root = BytecodeCallHierarchy.createRoots(new IMember[] { baseHelp() },
                IJavaSearchConstants.REFERENCES)[0];
        inBackground(() -> root.getCalls(new NullProgressMonitor()));
        page.closeEditor(first, false);
        page.closeEditor(openEditor(page, "User.class"), false); //$NON-NLS-1$

        assertEquals(HELP, hierarchyMemberAt(page, "Base.class", HELP + "(", 1)); //$NON-NLS-1$ //$NON-NLS-2$
        assertEquals("useMissing", hierarchyMemberAt(page, "User.class", "gone(", -1000)); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
    }

    private JavaEditor openEditor(IWorkbenchPage page, String classFile) throws Exception {
        return (JavaEditor) page.openEditor(
                EditorUtility.getEditorInput(setup.jarRoot().getPackageFragment("pkg").getOrdinaryClassFile(classFile)), //$NON-NLS-1$
                JavaDecompilerPlugin.EDITOR_ID);
    }

    // A negative shift selects the start of the line holding the token.
    private String hierarchyMemberAt(IWorkbenchPage page, String classFile, String token, int shift) throws Exception {
        JavaEditor editor = openEditor(page, classFile);
        try {
            String source = editor.getDocumentProvider().getDocument(editor.getEditorInput()).get();
            int found = source.indexOf(token);
            int offset = shift < 0 ? source.lastIndexOf('\n', found) + 1 : found + shift;
            List<IMember> members = new ArrayList<>();
            new OpenBytecodeCallHierarchyAction(editor) {
                @Override
                protected void openCallHierarchy(IMember[] opened) {
                    members.addAll(List.of(opened));
                }
            }.run(new TextSelection(offset, 0));
            assertEquals(1, members.size());
            return members.get(0).getElementName();
        } finally {
            page.closeEditor(editor, false);
        }
    }

    private IType baseType() {
        return setup.jarRoot().getPackageFragment("pkg").getOrdinaryClassFile("Base.class").getType(); //$NON-NLS-1$ //$NON-NLS-2$
    }

    private IMethod baseHelp() {
        return baseType().getMethod(HELP, new String[0]);
    }

    private IJavaSearchScope scope() {
        return SearchEngine.createJavaSearchScope(new IJavaElement[] { setup.jarRoot() });
    }

    private static List<Match> search(QuerySpecification specification) throws Exception {
        return inBackground(() -> {
            List<Match> matches = new ArrayList<>();
            new ApplicationLibrarySearchParticipant().search(matches::add, specification, new NullProgressMonitor());
            return matches;
        });
    }

    // Waiting for the index is only possible off the UI thread, which must keep dispatching meanwhile.
    private static <T> T inBackground(Callable<T> callable) throws Exception {
        FutureTask<T> task = new FutureTask<>(callable);
        Thread thread = new Thread(task, "bytecode-member-search-test"); //$NON-NLS-1$
        thread.start();
        Display display = Display.getCurrent();
        while (thread.isAlive()) {
            thread.join(25L);
            while (display != null && display.readAndDispatch()) {
                // drain pending UI events
            }
        }
        return task.get();
    }

    private static void add(JarOutputStream output, String name, byte[] bytes) throws Exception {
        output.putNextEntry(new JarEntry(name + ".class")); //$NON-NLS-1$
        output.write(bytes);
        output.closeEntry();
    }

    private static ClassWriter classWriter(String name, String superName) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, superName, null);
        return writer;
    }

    private static byte[] emptyClass(String name, String superName) {
        ClassWriter writer = classWriter(name, superName);
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] baseClass() {
        ClassWriter writer = classWriter("pkg/Base", "java/lang/Object"); //$NON-NLS-1$ //$NON-NLS-2$
        writer.visitField(Opcodes.ACC_PUBLIC, "count", "I", null, null).visitEnd(); //$NON-NLS-1$ //$NON-NLS-2$
        for (String descriptor : new String[] { "()V", "(I)V" }) { //$NON-NLS-1$ //$NON-NLS-2$
            MethodVisitor method = writer.visitMethod(Opcodes.ACC_PUBLIC, HELP, descriptor, null, null);
            method.visitCode();
            method.visitInsn(Opcodes.RETURN);
            method.visitMaxs(0, 0);
            method.visitEnd();
        }
        writer.visitEnd();
        return writer.toByteArray();
    }

    // Calls both overloads through pkg/Sub, which declares neither.
    private static byte[] userClass() {
        ClassWriter writer = classWriter("pkg/User", "java/lang/Object"); //$NON-NLS-1$ //$NON-NLS-2$
        MethodVisitor method = writer.visitMethod(Opcodes.ACC_PUBLIC, "useNoArgument", "(Lpkg/Sub;)V", null, null); //$NON-NLS-1$ //$NON-NLS-2$
        method.visitCode();
        method.visitVarInsn(Opcodes.ALOAD, 1);
        method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "pkg/Sub", HELP, "()V", false); //$NON-NLS-1$ //$NON-NLS-2$
        method.visitVarInsn(Opcodes.ALOAD, 1);
        method.visitFieldInsn(Opcodes.GETFIELD, "pkg/Sub", "count", "I"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        method.visitInsn(Opcodes.POP);
        method.visitInsn(Opcodes.RETURN);
        method.visitMaxs(0, 0);
        method.visitEnd();
        method = writer.visitMethod(Opcodes.ACC_PUBLIC, "useArgument", "(Lpkg/Sub;)V", null, null); //$NON-NLS-1$ //$NON-NLS-2$
        method.visitCode();
        method.visitVarInsn(Opcodes.ALOAD, 1);
        method.visitInsn(Opcodes.ICONST_0);
        method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "pkg/Sub", HELP, "(I)V", false); //$NON-NLS-1$ //$NON-NLS-2$
        method.visitInsn(Opcodes.RETURN);
        method.visitMaxs(0, 0);
        method.visitEnd();
        callMissingType(writer, "useMissing", "gone"); //$NON-NLS-1$ //$NON-NLS-2$
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] innerClass() {
        ClassWriter writer = classWriter("pkg/User$Inner", "java/lang/Object"); //$NON-NLS-1$ //$NON-NLS-2$
        callMissingType(writer, "useNested", "nested"); //$NON-NLS-1$ //$NON-NLS-2$
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static void callMissingType(ClassWriter writer, String caller, String callee) {
        MethodVisitor method = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, caller, "()V", null, null); //$NON-NLS-1$
        method.visitCode();
        method.visitMethodInsn(Opcodes.INVOKESTATIC, "pkg/Missing", callee, "()V", false); //$NON-NLS-1$ //$NON-NLS-2$
        method.visitInsn(Opcodes.RETURN);
        method.visitMaxs(0, 0);
        method.visitEnd();
    }

    // Only read by the member lookup, so it does not need to be verifiable.
    private static byte[] handleClass() {
        ClassWriter writer = classWriter("pkg/Handles", "java/lang/Object"); //$NON-NLS-1$ //$NON-NLS-2$
        MethodVisitor method = writer.visitMethod(Opcodes.ACC_PUBLIC, "handles", "()V", null, null); //$NON-NLS-1$ //$NON-NLS-2$
        method.visitCode();
        Handle invoke = new Handle(Opcodes.H_INVOKEVIRTUAL, "pkg/Base", HELP, "()V", false); //$NON-NLS-1$ //$NON-NLS-2$
        method.visitInvokeDynamicInsn("run", "()V", //$NON-NLS-1$ //$NON-NLS-2$
                new Handle(Opcodes.H_INVOKESTATIC, "pkg/Base", "bootstrap", "()V", false), invoke, "constant"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
        method.visitLdcInsn(new Handle(Opcodes.H_GETFIELD, "pkg/Base", "count", "I", false)); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        method.visitInsn(Opcodes.RETURN);
        method.visitMaxs(0, 0);
        method.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }
}
