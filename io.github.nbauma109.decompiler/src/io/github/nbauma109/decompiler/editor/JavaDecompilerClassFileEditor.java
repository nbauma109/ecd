/*******************************************************************************
 * © 2017 Chen Chao (@cnfree)
 * © 2017 Pascal Bihler (@pbi-qfs)
 * © 2017-2018 Robert Zenz (@RobertZenz)
 * © 2018 helospark (@helospark)
 * © 2021 Jan Peter Stotz (@jpstotz)
 * © 2022-2026 Nicolas Baumann (@nbauma109)
 * © 2026 Hélios GILLES (@RoiSoleil)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/

package io.github.nbauma109.decompiler.editor;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.ResourceBundle;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.eclipse.core.filesystem.EFS;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IPath;
import org.eclipse.core.runtime.Path;
import org.eclipse.core.runtime.Status;
import org.eclipse.jdt.core.Flags;
import org.eclipse.jdt.core.IBuffer;
import org.eclipse.jdt.core.IClassFile;
import org.eclipse.jdt.core.IField;
import org.eclipse.jdt.core.IJavaElement;
import org.eclipse.jdt.core.IMethod;
import org.eclipse.jdt.core.IOrdinaryClassFile;
import org.eclipse.jdt.core.IPackageFragment;
import org.eclipse.jdt.core.IPackageFragmentRoot;
import org.eclipse.jdt.core.ISourceReference;
import org.eclipse.jdt.core.IType;
import org.eclipse.jdt.core.JavaModelException;
import org.eclipse.jdt.core.Signature;
import org.eclipse.jdt.internal.core.BufferManager;
import org.eclipse.jdt.internal.core.ClassFile;
import org.eclipse.jdt.internal.core.PackageFragment;
import org.eclipse.jdt.internal.ui.actions.CompositeActionGroup;
import org.eclipse.jdt.internal.ui.javaeditor.ClassFileEditor;
import org.eclipse.jdt.internal.ui.javaeditor.EditorUtility;
import org.eclipse.jdt.internal.ui.javaeditor.IClassFileEditorInput;
import org.eclipse.jdt.internal.ui.javaeditor.InternalClassFileEditorInput;
import org.eclipse.jdt.ui.IPackagesViewPart;
import org.eclipse.jdt.ui.JavaUI;
import org.eclipse.jdt.ui.StandardJavaElementContentProvider;
import org.eclipse.jface.action.Action;
import org.eclipse.jface.action.IAction;
import org.eclipse.jface.preference.IPreferenceStore;
import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.IFindReplaceTarget;
import org.eclipse.jface.text.source.SourceViewer;
import org.eclipse.jface.viewers.ISelectionProvider;
import org.eclipse.jface.viewers.IStructuredSelection;
import org.eclipse.jface.viewers.SelectionChangedEvent;
import org.eclipse.jface.viewers.StructuredSelection;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.StackLayout;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.events.PaintEvent;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Label;
import org.eclipse.ui.IEditorInput;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.IFileEditorInput;
import org.eclipse.ui.IViewPart;
import org.eclipse.ui.IWorkbenchCommandConstants;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.actions.ActionGroup;
import org.eclipse.ui.ide.FileStoreEditorInput;
import org.eclipse.ui.part.IShowInSource;
import org.eclipse.ui.part.ShowInContext;
import org.eclipse.ui.texteditor.FindNextAction;
import org.eclipse.ui.texteditor.FindReplaceAction;
import org.eclipse.ui.texteditor.GotoLineAction;
import org.eclipse.ui.texteditor.IAbstractTextEditorHelpContextIds;
import org.eclipse.ui.texteditor.ITextEditor;
import org.eclipse.ui.texteditor.ITextEditorActionConstants;
import org.eclipse.ui.texteditor.ITextEditorActionDefinitionIds;
import org.eclipse.ui.texteditor.IWorkbenchActionDefinitionIds;
import org.eclipse.ui.texteditor.IncrementalFindAction;

import io.github.nbauma109.decompiler.JavaDecompilerPlugin;
import io.github.nbauma109.decompiler.actions.BytecodeSearchActions;
import io.github.nbauma109.decompiler.actions.DecompileActionGroup;
import io.github.nbauma109.decompiler.util.ClassUtil;
import io.github.nbauma109.decompiler.util.DecompileUtil;
import io.github.nbauma109.decompiler.util.FileUtil;
import io.github.nbauma109.decompiler.util.Logger;
import io.github.nbauma109.decompiler.util.ReflectionUtils;
import io.github.nbauma109.decompiler.util.UIUtil;

@SuppressWarnings("restriction")
public class JavaDecompilerClassFileEditor extends ClassFileEditor {

    private static final String NO_LINE_NUMBER = "// Warning: No line numbers available in class file"; //$NON-NLS-1$
    private static final Pattern LINE_NUMBER_COMMENT = Pattern.compile("/\\*\\s*\\d+\\s*\\*/");
    private static final String FIND_TARGET_FIELD = "fTarget"; //$NON-NLS-1$
    private static final String CLASS_FILE_EXTENSION = ".class"; //$NON-NLS-1$
    private static final String NESTED_CLASS_SEPARATOR = "$"; //$NON-NLS-1$

    private IBuffer classBuffer;
    private boolean sourceShown = false;
    private boolean selectionChange = false;
    private ISourceReference selectedElement = null;
    private String decompilerType = null;
    private Composite loadingComposite;
    private Canvas loadingSpinner;
    private int loadingSpinnerFrame = 0;
    private IJavaElement nestedOpenTarget;
    private IClassFile nestedOpenClassFile;
    private int externalTextSelectionSequence;
    private int packageExplorerRevealSequence;
    private Runnable pendingPackageExplorerReveal150;
    private Runnable pendingPackageExplorerReveal750;
    private Runnable pendingPackageExplorerReveal1500;

    public ISourceReference getSelectedElement() {
        return selectedElement;
    }

    public void setDecompilerType(String decompilerType) {
        this.decompilerType = decompilerType;
    }

    public void setEditorTitleImage(Image image) {
        super.setTitleImage(image);
    }

    private boolean doOpenBuffer(IEditorInput input, boolean force) throws JavaModelException {
        IPreferenceStore prefs = JavaDecompilerPlugin.getDefault().getPreferenceStore();
        return doOpenBuffer(input, prefs.getString(JavaDecompilerPlugin.DECOMPILER_TYPE), force);
    }

    private boolean doOpenBuffer(IEditorInput input, String type, boolean force) throws JavaModelException {
        IPreferenceStore prefs = JavaDecompilerPlugin.getDefault().getPreferenceStore();
        boolean reuseBuf = prefs.getBoolean(JavaDecompilerPlugin.REUSE_BUFFER);
        boolean always = prefs.getBoolean(JavaDecompilerPlugin.IGNORE_EXISTING);
        return doOpenBuffer(input, type, force, reuseBuf, always);
    }

    private boolean doOpenBuffer(IEditorInput input, String type, boolean force, boolean reuseBuf, boolean always)
            throws JavaModelException {
        if (JavaDecompilerPlugin.getDefault().isDebug() || UIUtil.isDebugPerspective()) {
            reuseBuf = false;
        }

        if (input instanceof IClassFileEditorInput in) {

            boolean opened = false;
            IClassFile cf = ClassUtil.getTopLevelClassFile(in.getClassFile());

            decompilerType = type;
            String origSrc = cf.getSource();
            if (origSrc == null || always || !reuseBuf || debugOptionChange(origSrc) || force) {
                DecompilerSourceMapper sourceMapper = JavaDecompilerPlugin.getDefault().getSourceMapper(decompilerType);
                IType typeToDecompile = getType(cf);
                char[] src = sourceMapper == null || typeToDecompile == null ? null : sourceMapper.findSource(typeToDecompile);
                if (src == null) {
                    return false;
                }
                char[] markedSrc = src;
                classBuffer = BufferManager.createBuffer(cf);
                classBuffer.setContents(markedSrc);
                getBufferManager().addBuffer(classBuffer);

                sourceMapper.mapSourceSwitch(typeToDecompile, markedSrc, true);

                ClassFileSourceMap.updateSource(getBufferManager(), (ClassFile) cf, markedSrc);

                opened = true;
            }
            return opened;

        }
        return false;
    }

    public void clearSelection() {
        if (getSourceViewer() != null && getSourceViewer().getTextWidget() != null
                && !getSourceViewer().getTextWidget().isDisposed()) {
            getSourceViewer().getTextWidget().setSelectionRange(0, 0);
        }
    }

    @Override
    public boolean isDirty() {
        return false;
    }

    @Override
    protected void selectionChanged() {
        selectionChange = true;
        super.selectionChanged();
        selectionChange = false;
    }

    @Override
    public void setSelection(ISourceReference reference, boolean moveCursor) {
        if (isExternalTextSelectionProtected(reference)) {
            return;
        }
        if (reference == null) {
            selectedElement = null;
            super.setSelection(reference, moveCursor);
            return;
        }
        ISourceReference selection = resolveSelectionTarget(reference);
        super.setSelection(selection, moveCursor);
        if (moveCursor) {
            /*
             * The cursor only has to move when the selection comes from an explicit navigation such as
             * opening a member or choosing it in the outline. Eclipse also calls this method with
             * moveCursor set to false to keep the highlight in sync while the user scrolls or types,
             * and revealing the nested declaration at that moment would pull the editor back to it.
             */
            revealNestedDeclaration(selection);
        }

        this.selectedElement = selection;
        syncPackageExplorer(selection);
    }

    @Override
    public void setSelection(IJavaElement element) {
        if (isExternalTextSelectionProtected(element)) {
            return;
        }
        IJavaElement selection = resolveJavaElementSelectionTarget(element);
        if (selection instanceof ISourceReference sourceReference) {
            setSelection(sourceReference, true);
            return;
        }
        super.setSelection(selection);
    }

    public void protectExternalTextSelection() {
        nestedOpenTarget = null;
        nestedOpenClassFile = null;
        Display display = Display.getDefault();
        if (display == null || display.isDisposed()) {
            externalTextSelectionSequence++;
            return;
        }

        int sequence = ++externalTextSelectionSequence;
        display.timerExec(1000, () -> {
            if (externalTextSelectionSequence == sequence) {
                externalTextSelectionSequence = 0;
            }
        });
    }

    private boolean isExternalTextSelectionProtected(Object selection) {
        return externalTextSelectionSequence != 0 && selection instanceof IJavaElement;
    }

    @Override
    protected IJavaElement getCorrespondingElement(IJavaElement element) {
        IJavaElement selection = resolveJavaElementSelectionTarget(element);
        if (selection != null && !selection.equals(element)) {
            return selection;
        }
        return super.getCorrespondingElement(element);
    }

    @Override
    public void setHighlightRange(int offset, int length, boolean moveCursor) {
        super.setHighlightRange(offset, length, moveCursor);

        if (selectionChange) {
            return;
        }

        IClassFileEditorInput classFileEditorInput = (IClassFileEditorInput) getEditorInput();
        final IClassFile file = classFileEditorInput.getClassFile();

        Display.getDefault().asyncExec(() -> {
            try {
                DecompileUtil.updateBuffer(file, file.getBuffer().getContents());
            } catch (JavaModelException e) {
                Logger.debug(e);
            }
        });

        final StyledText widget = getSourceViewer().getTextWidget();
        widget.getDisplay().asyncExec(() -> {
            if (!widget.isDisposed() && widget.getVerticalBar() != null) {
                int selection = widget.getVerticalBar().getSelection();

                if (selection > 0 && selection < widget.getBounds().height / 2
                        && widget.getLocationAtOffset(widget.getSelection().x).y + selection
                        + widget.getLineHeight() * 2 < widget.getBounds().height) {
                    ReflectionUtils.invokeMethod(widget, "scrollVertical", new Class[] { //$NON-NLS-1$
                            int.class, boolean.class }, new Object[] { -selection, true });
                }
            }
        });
    }

    private static boolean debugOptionChange(String source) {
        return isDebug(source) != ClassUtil.isDebug();
    }

    public static boolean isDebug(String source) {
        if (source == null) {
            return false;
        }
        Matcher matcher = LINE_NUMBER_COMMENT.matcher(source);
        return matcher.find() || source.indexOf(NO_LINE_NUMBER) != -1;
    }

    public IBuffer getClassBuffer() {
        return classBuffer;
    }

    private void callSuperDoSetInput(IEditorInput input) throws CoreException {
        super.doSetInput(input);
        refreshSemanticHighlighting();
        updateTitleImage();
        revealNestedOpenTarget();
    }

    /**
     * Sets editor input only if buffer was actually opened.
     *
     * @param force if <code>true</code> initialize no matter what
     */
    public void doSetInput(boolean force) {
        IEditorInput input = getEditorInput();
        try {
            if (doOpenBuffer(input, force)) {
                callSuperDoSetInput(input);
            }
        } catch (Exception e) {
            JavaDecompilerPlugin.logError(e, ""); //$NON-NLS-1$
        }
    }

    public void doSetInput(String type, boolean force) {
        IEditorInput input = getEditorInput();
        try {
            if (doOpenBuffer(input, type, force)) {
                callSuperDoSetInput(input);
            }
        } catch (Exception e) {
            JavaDecompilerPlugin.logError(e, ""); //$NON-NLS-1$
        }
    }

    public boolean refreshContentIfNeeded() {
        IDocument document = getCurrentDocument();
        if (document == null || isBlank(document)) {
            showLoadingPlaceholder();
            doSetInput(true);
            showSource();
            return true;
        }

        String code = document.get();
        if (ClassUtil.isDebug() != isDebug(code)) {
            doSetInput(false);
            showSource();
            return true;
        }
        return false;
    }

    private IDocument getCurrentDocument() {
        if (getViewer() != null && getViewer().getDocument() != null) {
            return getViewer().getDocument();
        }
        if (getSourceViewer() != null && getSourceViewer().getDocument() != null) {
            return getSourceViewer().getDocument();
        }
        return null;
    }

    private boolean isBlank(IDocument document) {
        int length = document.getLength();
        if (length == 0) {
            return true;
        }
        try {
            for (int i = 0; i < length; i++) {
                if (!Character.isWhitespace(document.getChar(i))) {
                    return false;
                }
            }
            return true;
        } catch (BadLocationException e) {
            JavaDecompilerPlugin.logError(e, ""); //$NON-NLS-1$
            return document.get().isBlank();
        }
    }

    @Override
    protected void doSetInput(IEditorInput input) throws CoreException {
        nestedOpenTarget = getNestedOpenTarget(input);
        input = getTopLevelEditorInput(input);
        switch (input) {
            case IFileEditorInput in -> {
                String filePath = UIUtil.getPathLocation(in.getStorage().getFullPath());
                if (filePath == null || !new File(filePath).exists()) {
                    callSuperDoSetInput(input);
                } else {
                    doSetInput(new DecompilerClassEditorInput(EFS.getLocalFileSystem().getStore(new Path(filePath))));
                }
            }
            case FileStoreEditorInput storeInput -> {
                IPreferenceStore prefs = JavaDecompilerPlugin.getDefault().getPreferenceStore();
                decompilerType = prefs.getString(JavaDecompilerPlugin.DECOMPILER_TYPE);
                String source = DecompileUtil.decompiler(storeInput, decompilerType);

                if (source != null) {
                    String packageName = DecompileUtil.getPackageName(source);
                    String classFullName = packageName == null ? storeInput.getName()
                            : packageName + "." //$NON-NLS-1$
                            + storeInput.getName().replaceAll("(?i)\\.class", //$NON-NLS-1$
                                    ""); //$NON-NLS-1$

                    File file = new File(System.getProperty("java.io.tmpdir"), //$NON-NLS-1$
                            storeInput.getName().replaceAll("(?i)\\.class", //$NON-NLS-1$
                                    System.currentTimeMillis() + ".java")); //$NON-NLS-1$
                    FileUtil.writeToFile(file, source, ResourcesPlugin.getEncoding());
                    file.deleteOnExit();

                    DecompilerClassEditorInput editorInput = new DecompilerClassEditorInput(
                            EFS.getLocalFileSystem().getStore(new Path(file.getAbsolutePath())));
                    editorInput.setToolTipText(classFullName);

                    IEditorPart editor = PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage()
                            .openEditor(editorInput, "org.eclipse.jdt.ui.CompilationUnitEditor"); //$NON-NLS-1$
                    try {
                        ReflectionUtils.invokeMethod(editor, "setPartName", //$NON-NLS-1$
                                new Class[] { String.class }, new String[] { getPartTitle(storeInput.getName()) });

                        Image decompilerImage = resolveDecompilerTitleImage();
                        if (isUsableImage(decompilerImage)) {
                            ReflectionUtils.invokeMethod(editor, "setTitleImage", //$NON-NLS-1$
                                    new Class[] { Image.class },
                                    new Object[] { decompilerImage });
                        }

                        ReflectionUtils.setFieldValue(editor, "fIsEditingDerivedFileAllowed", //$NON-NLS-1$
                                Boolean.valueOf(false));
                    } catch (Exception e) {
                        JavaDecompilerPlugin.logError(e, ""); //$NON-NLS-1$
                    }
                }
                Display.getDefault().asyncExec(() -> JavaDecompilerClassFileEditor.this.getEditorSite().getPage()
                        .closeEditor(JavaDecompilerClassFileEditor.this, false));

                throw new CoreException(new Status(8, JavaDecompilerPlugin.PLUGIN_ID, 1, "", //$NON-NLS-1$
                        null));
            }
            default -> {
                if (input instanceof InternalClassFileEditorInput classInput) {

                    if (classInput.getClassFile().getParent() instanceof PackageFragment) {
                        doOpenBuffer(input, false);
                    } else {
                        IPath relativePath = classInput.getClassFile().getParent().getPath();
                        String location = UIUtil.getPathLocation(relativePath);
                        if (!FileUtil.isZipFile(location) && !FileUtil.isZipFile(relativePath.toOSString())) {
                            String filePath = UIUtil.getPathLocation(classInput.getClassFile().getPath());
                            if (filePath != null) {
                                DecompilerClassEditorInput editorInput = new DecompilerClassEditorInput(
                                        EFS.getLocalFileSystem().getStore(new Path(filePath)));
                                doSetInput(editorInput);
                            } else {
                                doSetInput(new DecompilerClassEditorInput(
                                        EFS.getLocalFileSystem().getStore(classInput.getClassFile().getPath())));
                            }
                            return;
                        }
                    }
                }
                try {
                    doOpenBuffer(input, false);
                } catch (JavaModelException e) {
                    IClassFileEditorInput classFileEditorInput = (IClassFileEditorInput) input;
                    IClassFile file = classFileEditorInput.getClassFile();

                    if (file.getSourceRange() == null && file.getBytes() != null && ClassUtil.isClassFile(file.getBytes())) {
                        File classFile = new File(JavaDecompilerPlugin.getDefault().getPreferenceStore()
                                .getString(JavaDecompilerPlugin.TEMP_DIR), file.getElementName());
                        try {
                            try (FileOutputStream fos = new FileOutputStream(classFile)) {
                                fos.write(file.getBytes());
                            }

                            doSetInput(new DecompilerClassEditorInput(
                                    EFS.getLocalFileSystem().getStore(new Path(classFile.getAbsolutePath()))));
                            classFile.delete();
                            return;
                        } catch (IOException e1) {
                            JavaDecompilerPlugin.logError(e, ""); //$NON-NLS-1$
                        } finally {
                            if (classFile.exists()) {
                                classFile.delete();
                            }
                        }
                    }
                }

                callSuperDoSetInput(input);
            }
        }
    }

    private IEditorInput getTopLevelEditorInput(IEditorInput input) {
        if (input instanceof IClassFileEditorInput classFileInput) {
            IClassFile classFile = classFileInput.getClassFile();
            IClassFile topLevelClassFile = ClassUtil.getTopLevelClassFile(classFile);
            if (topLevelClassFile != null && !topLevelClassFile.equals(classFile)) {
                IEditorInput topLevelInput = EditorUtility.getEditorInput(topLevelClassFile);
                if (topLevelInput != null) {
                    return topLevelInput;
                }
            }
        }
        return input;
    }

    private IJavaElement getNestedOpenTarget(IEditorInput input) {
        if (input instanceof IClassFileEditorInput classFileInput) {
            IClassFile classFile = classFileInput.getClassFile();
            IClassFile topLevelClassFile = ClassUtil.getTopLevelClassFile(classFile);
            if (topLevelClassFile != null && !topLevelClassFile.equals(classFile)) {
                nestedOpenClassFile = classFile;
                return findNestedType(topLevelClassFile, classFile);
            }
        }
        nestedOpenClassFile = null;
        return null;
    }

    private ISourceReference resolveSelectionTarget(ISourceReference reference) {
        if (!(reference instanceof IJavaElement javaElement)) {
            return reference;
        }
        IJavaElement nestedElement = resolveJavaElementSelectionTarget(javaElement);
        return nestedElement instanceof ISourceReference sourceReference ? sourceReference : reference;
    }

    private IJavaElement resolveJavaElementSelectionTarget(IJavaElement javaElement) {
        if (javaElement == null) {
            return null;
        }
        if (belongsToEditorInput(javaElement)) {
            rememberNestedSelection(javaElement);
            return javaElement;
        }

        IClassFile classFile = getClassFile(javaElement);
        IClassFile editorClassFile = getEditorClassFile();
        if (classFile == null || editorClassFile == null || editorClassFile.equals(classFile)) {
            return javaElement;
        }

        nestedOpenClassFile = classFile;
        IJavaElement nestedElement = findNestedElement(javaElement, editorClassFile, classFile);
        nestedOpenTarget = nestedElement;
        return nestedElement;
    }

    private IJavaElement findNestedElement(IJavaElement javaElement, IClassFile editorClassFile,
            IClassFile classFile) {
        IJavaElement nestedType = findNestedType(editorClassFile, classFile);
        if (!(nestedType instanceof IType type)) {
            return nestedType;
        }
        if (javaElement instanceof IType) {
            return type;
        }
        if (javaElement instanceof IMethod method) {
            return findNestedMethod(type, method);
        }
        if (javaElement instanceof IField field) {
            IField nestedField = type.getField(field.getElementName());
            return nestedField.exists() ? nestedField : type;
        }
        return type;
    }

    private IJavaElement findNestedMethod(IType type, IMethod method) {
        try {
            String methodName = method.isConstructor() ? type.getElementName() : method.getElementName();
            IMethod nestedMethod = type.getMethod(methodName, method.getParameterTypes());
            return nestedMethod.exists() ? nestedMethod : type;
        } catch (JavaModelException e) {
            Logger.debug(e);
            return type;
        }
    }

    private void rememberNestedSelection(IJavaElement javaElement) {
        IClassFile editorClassFile = getEditorClassFile();
        IType editorType = getType(editorClassFile);
        IType type = declaringType(javaElement);
        if (type == null || editorType == null) {
            nestedOpenTarget = null;
            nestedOpenClassFile = null;
            return;
        }
        if (editorType.equals(type)) {
            nestedOpenTarget = null;
            nestedOpenClassFile = null;
            return;
        }
        nestedOpenTarget = javaElement;
        nestedOpenClassFile = findNestedClassFile(type, editorClassFile);
    }

    private IType declaringType(IJavaElement javaElement) {
        if (javaElement instanceof IType type) {
            return type;
        }
        if (javaElement instanceof IMethod method) {
            return method.getDeclaringType();
        }
        if (javaElement instanceof IField field) {
            return field.getDeclaringType();
        }
        IJavaElement type = javaElement.getAncestor(IJavaElement.TYPE);
        return type instanceof IType declaringType ? declaringType : null;
    }

    private boolean belongsToEditorInput(IJavaElement javaElement) {
        IClassFile editorClassFile = getEditorClassFile();
        IClassFile classFile = getClassFile(javaElement);
        return editorClassFile != null && editorClassFile.equals(classFile);
    }

    private boolean revealNestedDeclaration(ISourceReference selection) {
        if (!(selection instanceof IJavaElement javaElement)) {
            return false;
        }
        IClassFile editorClassFile = getEditorClassFile();
        IClassFile nestedClassFile = nestedOpenClassFile;
        IDocument document = getCurrentDocument();
        if (editorClassFile == null || nestedClassFile == null || editorClassFile.equals(nestedClassFile)
                || document == null) {
            return false;
        }

        String source = document.get();
        int typeOffset = findNestedTypeDeclarationOffset(source, editorClassFile, nestedClassFile);
        if (typeOffset < 0) {
            return false;
        }

        int typeEnd = findDeclarationBlockEnd(source, typeOffset);
        int offset = nestedDeclarationOffset(source, javaElement, nestedClassFile, typeOffset, typeEnd);
        int length = nestedDeclarationLength(javaElement, nestedClassFile);
        if (offset < 0 || length <= 0) {
            return false;
        }

        selectAndReveal(offset, length);
        return true;
    }

    private int nestedDeclarationOffset(String source, IJavaElement javaElement, IClassFile nestedClassFile,
            int typeOffset, int typeEnd) {
        if (javaElement instanceof IType) {
            return findTypeNameOffset(source, nestedClassFile, typeOffset);
        }
        if (javaElement instanceof IMethod method) {
            return findMethodNameOffset(source, method, nestedClassFile, typeOffset, typeEnd);
        }
        if (javaElement instanceof IField field) {
            return findFieldNameOffset(source, field, typeOffset, typeEnd);
        }
        return -1;
    }

    private int nestedDeclarationLength(IJavaElement javaElement, IClassFile nestedClassFile) {
        if (javaElement instanceof IMethod method) {
            return sourceMethodName(method, nestedClassFile).length();
        }
        if (javaElement instanceof IField field) {
            return field.getElementName().length();
        }
        return simpleClassName(nestedClassFile).length();
    }

    private int findNestedTypeDeclarationOffset(String source, IClassFile editorClassFile, IClassFile nestedClassFile) {
        String topLevelName = stripClassExtension(editorClassFile.getElementName());
        String nestedName = stripClassExtension(nestedClassFile.getElementName());
        if (!nestedName.startsWith(topLevelName + NESTED_CLASS_SEPARATOR)) {
            return -1;
        }

        String suffix = nestedName.substring(topLevelName.length() + 1);
        int topLevelOffset = findTypeDeclarationOffset(source, sourceTypeSegment(topLevelName), 0);
        int fromOffset = topLevelOffset < 0 ? 0 : topLevelOffset;
        return resolveNestedSourceOffset(source, suffix, fromOffset, fromOffset);
    }

    private int resolveNestedSourceOffset(String source, String suffix, int fromOffset, int enclosingTypeOffset) {
        if (suffix.isEmpty()) {
            return fromOffset;
        }
        String[] parts = suffix.split("\\$", -1); //$NON-NLS-1$
        StringBuilder candidate = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                candidate.append(NESTED_CLASS_SEPARATOR);
            }
            candidate.append(parts[i]);
            String sourceSegment = sourceTypeSegment(candidate.toString());
            int localOrdinal = localClassOrdinal(candidate.toString());
            int typeOffset = sourceSegment.isEmpty() ? -1
                    : findTypeDeclarationOffset(source, sourceSegment, fromOffset, enclosingTypeOffset, localOrdinal);
            if (typeOffset < 0) {
                continue;
            }
            String remaining = suffix.substring(candidate.length());
            if (remaining.isEmpty()) {
                return typeOffset;
            }
            int openBrace = source.indexOf('{', typeOffset);
            int innerFrom = openBrace < 0 ? typeOffset + sourceSegment.length() : openBrace + 1;
            int deeper = resolveNestedSourceOffset(source, remaining.substring(1), innerFrom, typeOffset);
            if (deeper >= 0) {
                return deeper;
            }
            // child matched but deeper resolution failed — try a longer candidate at this level
        }
        return -1;
    }

    public String sourceTypeSegment(String classFileSegment) {
        int offset = 0;
        while (offset < classFileSegment.length() && Character.isDigit(classFileSegment.charAt(offset))) {
            offset++;
        }
        if (offset == 0 || offset >= classFileSegment.length()
                || !Character.isJavaIdentifierStart(classFileSegment.charAt(offset))) {
            return classFileSegment;
        }
        return classFileSegment.substring(offset);
    }

    private int findTypeDeclarationOffset(String source, String typeName, int fromIndex) {
        Matcher matcher = typeDeclarationMatcher(source, typeName);
        return matcher.find(Math.max(0, fromIndex)) ? matcher.start() : -1;
    }

    private int findTypeDeclarationOffset(String source, String typeName, int fromIndex, int enclosingTypeOffset,
            int localOrdinal) {
        if (localOrdinal <= 0) {
            return findTypeDeclarationOffset(source, typeName, fromIndex);
        }
        Matcher matcher = typeDeclarationMatcher(source, typeName);
        matcher.region(Math.max(0, fromIndex), source.length());
        int matchedLocalTypes = 0;
        while (matcher.find()) {
            if (JavaSourceMemberParser.isDirectTypeMember(source, enclosingTypeOffset, matcher.start())) {
                continue;
            }
            matchedLocalTypes++;
            if (matchedLocalTypes == localOrdinal) {
                return matcher.start();
            }
        }
        return -1;
    }

    private Matcher typeDeclarationMatcher(String source, String typeName) {
        return Pattern.compile("(?:@interface|\\b(?:class|interface|enum|record))\\s+" //$NON-NLS-1$
                + Pattern.quote(typeName) + "\\b").matcher(source); //$NON-NLS-1$
    }

    private int localClassOrdinal(String classFileSegment) {
        int offset = 0;
        while (offset < classFileSegment.length() && Character.isDigit(classFileSegment.charAt(offset))) {
            offset++;
        }
        if (offset == 0 || offset >= classFileSegment.length()
                || !Character.isJavaIdentifierStart(classFileSegment.charAt(offset))) {
            return -1;
        }
        return Integer.parseInt(classFileSegment.substring(0, offset));
    }

    private int findTypeNameOffset(String source, IClassFile nestedClassFile, int typeOffset) {
        String typeName = simpleClassName(nestedClassFile);
        int offset = source.indexOf(typeName, typeOffset);
        return offset >= typeOffset ? offset : -1;
    }

    private int findMethodNameOffset(String source, IMethod method, IClassFile nestedClassFile, int typeOffset,
            int typeEnd) {
        String methodName = sourceMethodName(method, nestedClassFile);
        Matcher matcher = Pattern.compile("\\b" + Pattern.quote(methodName) + "\\s*\\(").matcher(source); //$NON-NLS-1$ //$NON-NLS-2$
        matcher.region(typeOffset, boundedEnd(source, typeEnd));
        String[] parameterTypes = sourceParameterTypes(method, method.getParameterTypes());
        int fallback = -1;
        while (matcher.find()) {
            int openParenOffset = matcher.end() - 1;
            if (hasParameterCount(source, openParenOffset, parameterTypes.length)
                    && isMethodDeclaration(source, typeOffset, matcher.start(), openParenOffset)) {
                if (matchesParameterTypes(source, openParenOffset, parameterTypes)) {
                    return matcher.start();
                }
                if (fallback < 0) {
                    fallback = matcher.start();
                }
            }
        }
        return fallback;
    }

    private int findFieldNameOffset(String source, IField field, int typeOffset, int typeEnd) {
        Matcher matcher = Pattern.compile("\\b" + Pattern.quote(field.getElementName()) + "\\b").matcher(source); //$NON-NLS-1$ //$NON-NLS-2$
        matcher.region(typeOffset, boundedEnd(source, typeEnd));
        while (matcher.find()) {
            if (isFieldDeclaration(source, typeOffset, matcher.start(), matcher.end())) {
                return matcher.start();
            }
        }
        return -1;
    }

    private int boundedEnd(String source, int typeEnd) {
        return typeEnd < 0 ? source.length() : Math.min(typeEnd, source.length());
    }

    private String sourceMethodName(IMethod method, IClassFile nestedClassFile) {
        try {
            return method.isConstructor() ? simpleClassName(nestedClassFile) : method.getElementName();
        } catch (JavaModelException e) {
            Logger.debug(e);
            return method.getElementName();
        }
    }

    private String[] sourceParameterTypes(IMethod method, String[] parameterTypes) {
        if (hasSyntheticConstructorParameter(method, parameterTypes)) {
            return Arrays.copyOfRange(parameterTypes, 1, parameterTypes.length);
        }
        return parameterTypes;
    }

    private boolean hasSyntheticConstructorParameter(IMethod method, String[] parameterTypes) {
        if (parameterTypes.length == 0) {
            return false;
        }
        try {
            if (!method.isConstructor()) {
                return false;
            }
            IType type = method.getDeclaringType();
            return type != null
                    && (type.getDeclaringType() != null && !Flags.isStatic(type.getFlags())
                    || type.isLocal() || type.isAnonymous());
        } catch (JavaModelException e) {
            Logger.debug(e);
            return false;
        }
    }

    private String simpleClassName(IClassFile classFile) {
        String className = stripClassExtension(classFile.getElementName());
        int nestedSeparator = className.lastIndexOf(NESTED_CLASS_SEPARATOR);
        return sourceTypeSegment(nestedSeparator < 0 ? className : className.substring(nestedSeparator + 1));
    }

    private int findDeclarationBlockEnd(String source, int declarationOffset) {
        int openBrace = source.indexOf('{', declarationOffset);
        if (openBrace < 0) {
            return -1;
        }
        return JavaSourceMemberParser.findMatchingClose(source, openBrace, '{', '}');
    }

    private boolean hasParameterCount(String source, int openParenOffset, int expectedParameterCount) {
        int closeParen = JavaSourceMemberParser.findMatchingClose(source, openParenOffset, '(', ')');
        if (closeParen < 0) {
            return true;
        }
        String parameters = source.substring(openParenOffset + 1, closeParen).trim();
        if (parameters.isEmpty()) {
            return expectedParameterCount == 0;
        }
        return countParameters(parameters) == expectedParameterCount;
    }

    private boolean matchesParameterTypes(String source, int openParenOffset, String[] parameterTypes) {
        if (parameterTypes.length == 0) {
            return true;
        }
        int closeParen = JavaSourceMemberParser.findMatchingClose(source, openParenOffset, '(', ')');
        if (closeParen < 0) {
            return true;
        }
        String paramsStr = source.substring(openParenOffset + 1, closeParen).trim();
        if (paramsStr.isEmpty()) {
            return true;
        }
        List<String> sourceTypes = extractSourceParamTypes(paramsStr);
        if (sourceTypes.size() != parameterTypes.length) {
            return true;
        }
        for (int i = 0; i < parameterTypes.length; i++) {
            if (!matchesParameterType(parameterTypes[i], sourceTypes.get(i))) {
                return false;
            }
        }
        return true;
    }

    private static boolean matchesParameterType(String jdtSignature, String sourceType) {
        String normalizedSourceType = normalizeParameterType(sourceType);
        String normalizedJdtType = jdtSignatureToTypeName(jdtSignature);
        if (isQualifiedTypeName(normalizedSourceType)) {
            return normalizedJdtType.equals(normalizedSourceType);
        }
        return simpleTypeName(normalizedJdtType).equals(normalizedSourceType);
    }

    private static String normalizeParameterType(String typeName) {
        return typeName.trim().replace('$', '.');
    }

    private static boolean isQualifiedTypeName(String typeName) {
        int arrayStart = typeName.indexOf("[]"); //$NON-NLS-1$
        String elementName = arrayStart < 0 ? typeName : typeName.substring(0, arrayStart);
        return elementName.indexOf('.') >= 0;
    }

    private static String simpleTypeName(String typeName) {
        int arrayStart = typeName.indexOf("[]"); //$NON-NLS-1$
        String elementName = arrayStart < 0 ? typeName : typeName.substring(0, arrayStart);
        String suffix = arrayStart < 0 ? "" : typeName.substring(arrayStart); //$NON-NLS-1$
        int dot = elementName.lastIndexOf('.');
        return (dot < 0 ? elementName : elementName.substring(dot + 1)) + suffix;
    }

    private static String jdtSignatureToTypeName(String sig) {
        int arrayCount = 0;
        int pos = 0;
        while (pos < sig.length() && sig.charAt(pos) == '[') {
            arrayCount++;
            pos++;
        }
        String elementSig = sig.substring(pos);
        String baseName;
        if (elementSig.length() > 1 && elementSig.charAt(0) == 'L' && elementSig.endsWith(";")) { //$NON-NLS-1$
            String qualified = elementSig.substring(1, elementSig.length() - 1);
            baseName = qualified.replace('$', '.');
        } else {
            baseName = Signature.getSignatureSimpleName(elementSig);
        }
        if (arrayCount == 0) {
            return baseName;
        }
        StringBuilder sb = new StringBuilder(baseName);
        for (int i = 0; i < arrayCount; i++) {
            sb.append("[]"); //$NON-NLS-1$
        }
        return sb.toString();
    }

    private List<String> extractSourceParamTypes(String paramsStr) {
        List<String> types = new ArrayList<>();
        for (String part : splitByTopLevelComma(paramsStr)) {
            types.add(extractParamType(part.trim()));
        }
        return types;
    }

    private List<String> splitByTopLevelComma(String str) {
        List<String> parts = new ArrayList<>();
        int start = 0;
        int depth = 0;
        for (int i = 0; i < str.length(); i++) {
            char ch = str.charAt(i);
            if (ch == '<' || ch == '(') {
                depth++;
            } else if ((ch == '>' || ch == ')') && depth > 0) {
                depth--;
            } else if (ch == ',' && depth == 0) {
                parts.add(str.substring(start, i).trim());
                start = i + 1;
            }
        }
        parts.add(str.substring(start).trim());
        return parts;
    }

    private String stripLeadingModifiers(String param) {
        boolean changed = true;
        while (changed) {
            changed = false;
            if (param.startsWith("final ")) { //$NON-NLS-1$
                param = param.substring(6).trim();
                changed = true;
            }
            if (param.startsWith("@")) { //$NON-NLS-1$
                int spaceIdx = param.indexOf(' ');
                if (spaceIdx < 0) {
                    return param;
                }
                param = param.substring(spaceIdx).trim();
                changed = true;
            }
        }
        return param;
    }

    private String extractParamType(String param) {
        param = stripLeadingModifiers(param.trim());
        int lastSpace = -1;
        int depth = 0;
        for (int i = 0; i < param.length(); i++) {
            char ch = param.charAt(i);
            if (ch == '<') {
                depth++;
            } else if (ch == '>' && depth > 0) {
                depth--;
            } else if (ch == ' ' && depth == 0) {
                lastSpace = i;
            }
        }
        if (lastSpace < 0) {
            return param;
        }
        String typePart = param.substring(0, lastSpace).trim();
        int angleIdx = typePart.indexOf('<');
        if (angleIdx >= 0) {
            int lastAngle = typePart.lastIndexOf('>');
            String suffix = lastAngle >= 0 ? typePart.substring(lastAngle + 1) : ""; //$NON-NLS-1$
            typePart = typePart.substring(0, angleIdx) + suffix;
        }
        return typePart.replace("...", "[]"); //$NON-NLS-1$ //$NON-NLS-2$
    }

    private boolean isMethodDeclaration(String source, int typeOffset, int nameStart, int openParenOffset) {
        return JavaSourceMemberParser.isMethodDeclaration(source, typeOffset, nameStart, openParenOffset);
    }

    private boolean isFieldDeclaration(String source, int typeOffset, int nameStart, int nameEnd) {
        if (!JavaSourceMemberParser.isDirectTypeMember(source, typeOffset, nameStart)) {
            return false;
        }
        int nextToken = JavaSourceMemberParser.skipWhitespace(source, nameEnd);
        if (nextToken >= source.length()) {
            return false;
        }
        char next = source.charAt(nextToken);
        return next == ';' || next == '=' || next == ',';
    }

    private int countParameters(String parameters) {
        int count = 1;
        int genericDepth = 0;
        int parenDepth = 0;
        for (int i = 0; i < parameters.length(); i++) {
            char ch = parameters.charAt(i);
            if (ch == '<') {
                genericDepth++;
            } else if (ch == '>' && genericDepth > 0) {
                genericDepth--;
            } else if (ch == '(') {
                parenDepth++;
            } else if (ch == ')' && parenDepth > 0) {
                parenDepth--;
            } else if (ch == ',' && genericDepth == 0 && parenDepth == 0) {
                count++;
            }
        }
        return count;
    }

    private void revealNestedOpenTarget() {
        IJavaElement target = nestedOpenTarget;
        if (!(target instanceof ISourceReference sourceReference)) {
            return;
        }

        Display.getDefault().asyncExec(() -> {
            if (isEditorControlDisposed()) {
                return;
            }
            if (nestedOpenTarget != target) {
                return;
            }
            setSelection(sourceReference, true);
        });
    }

    private IJavaElement findNestedType(IClassFile topLevelClassFile, IClassFile nestedClassFile) {
        if (topLevelClassFile == null || nestedClassFile == null) {
            return null;
        }

        IType type = getType(topLevelClassFile);
        IType nestedType = getType(nestedClassFile);
        String topLevelName = stripClassExtension(topLevelClassFile.getElementName());
        String nestedName = stripClassExtension(nestedClassFile.getElementName());
        if (type == null || !nestedName.startsWith(topLevelName + NESTED_CLASS_SEPARATOR)) {
            return nestedType;
        }

        String suffix = nestedName.substring(topLevelName.length() + 1);
        IType resolved = resolveNestedType(type, suffix);
        return resolved != null ? resolved : nestedType;
    }

    /**
     * Resolves a nested type by traversing the type hierarchy using the given
     * {@code $}-separated suffix. At each level the candidate name grows by one
     * more {@code $}-delimited part so that simple names that themselves contain
     * {@code $} (e.g. {@code Inner$Proxy} as a direct member) are matched
     * correctly before falling back to a deeper traversal.
     */
    private IType resolveNestedType(IType parent, String suffix) {
        if (suffix.isEmpty()) {
            return parent;
        }
        String[] parts = suffix.split("\\$"); //$NON-NLS-1$
        StringBuilder candidate = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].isEmpty()) {
                return null;
            }
            if (i > 0) {
                candidate.append(NESTED_CLASS_SEPARATOR);
            }
            candidate.append(parts[i]);
            IType child = parent.getType(candidate.toString());
            if (child != null && child.exists()) {
                String remaining = suffix.substring(candidate.length());
                if (remaining.isEmpty()) {
                    return child;
                }
                // remaining starts with '$'; skip it and recurse
                IType deeper = resolveNestedType(child, remaining.substring(1));
                if (deeper != null) {
                    return deeper;
                }
                // child matched but deeper resolution failed – try a longer candidate
            }
        }
        return null;
    }

    private String stripClassExtension(String name) {
        if (name != null && name.endsWith(CLASS_FILE_EXTENSION)) {
            return name.substring(0, name.length() - CLASS_FILE_EXTENSION.length());
        }
        return name == null ? "" : name; //$NON-NLS-1$
    }

    private IType getType(IClassFile classFile) {
        if (classFile instanceof IOrdinaryClassFile ordinaryClassFile) {
            return ordinaryClassFile.getType();
        }
        return null;
    }

    private IClassFile getEditorClassFile() {
        if (getEditorInput() instanceof IClassFileEditorInput classFileInput) {
            return classFileInput.getClassFile();
        }
        return null;
    }

    private IClassFile getClassFile(IJavaElement javaElement) {
        if (javaElement instanceof IClassFile classFile) {
            return classFile;
        }
        IJavaElement classFile = javaElement.getAncestor(IJavaElement.CLASS_FILE);
        return classFile instanceof IClassFile cf ? cf : null;
    }

    private IClassFile findNestedClassFile(IType type, IClassFile editorClassFile) {
        String classFileName = getNestedClassFileName(type, editorClassFile);
        if (classFileName == null) {
            return null;
        }

        IJavaElement parent = editorClassFile.getParent();
        if (parent instanceof IPackageFragment pkg) {
            IClassFile classFile = pkg.getClassFile(classFileName);
            if (classFile.exists()) {
                return classFile;
            }
        }
        return null;
    }

    public String getNestedClassFileName(IType type, IClassFile editorClassFile) {
        String topLevelName = stripClassExtension(editorClassFile.getElementName());
        StringBuilder suffix = new StringBuilder();
        IType editorType = getType(editorClassFile);
        if (editorType == null) {
            return null;
        }
        IJavaElement current = type;
        while (current instanceof IType currentType && !editorType.equals(currentType)) {
            String segment = currentType.getElementName();
            if (segment.isBlank()) {
                return null;
            }
            suffix.insert(0, segment).insert(0, NESTED_CLASS_SEPARATOR);
            current = currentType.getParent();
        }
        if (suffix.isEmpty()) {
            return null;
        }
        return topLevelName + suffix + CLASS_FILE_EXTENSION;
    }

    private void syncPackageExplorer(ISourceReference selection) {
        if (!(selection instanceof IJavaElement javaElement)) {
            return;
        }
        if (!isPackageExplorerSyncEnabled()) {
            return;
        }

        IClassFile fallback = nestedOpenClassFile;
        Display display = Display.getDefault();
        if (display == null || display.isDisposed()) {
            return;
        }
        cancelPendingPackageExplorerReveals(display);

        int revealSequence = ++packageExplorerRevealSequence;
        display.asyncExec(createPackageExplorerRevealRunnable(revealSequence, javaElement, fallback));
        pendingPackageExplorerReveal150 = createPackageExplorerRevealRunnable(revealSequence, javaElement, fallback);
        display.timerExec(150, pendingPackageExplorerReveal150);
        pendingPackageExplorerReveal750 = createPackageExplorerRevealRunnable(revealSequence, javaElement, fallback);
        display.timerExec(750, pendingPackageExplorerReveal750);
        pendingPackageExplorerReveal1500 = createPackageExplorerRevealRunnable(revealSequence, javaElement, fallback);
        display.timerExec(1500, pendingPackageExplorerReveal1500);
    }

    private Runnable createPackageExplorerRevealRunnable(int revealSequence, IJavaElement javaElement,
            IClassFile fallback) {
        return () -> {
            if (revealSequence != packageExplorerRevealSequence || !isPackageExplorerSyncEnabled()) {
                return;
            }
            revealInPackageExplorer(javaElement, fallback);
        };
    }

    private void cancelPendingPackageExplorerReveals(Display display) {
        if (pendingPackageExplorerReveal150 != null) {
            display.timerExec(-1, pendingPackageExplorerReveal150);
            pendingPackageExplorerReveal150 = null;
        }
        if (pendingPackageExplorerReveal750 != null) {
            display.timerExec(-1, pendingPackageExplorerReveal750);
            pendingPackageExplorerReveal750 = null;
        }
        if (pendingPackageExplorerReveal1500 != null) {
            display.timerExec(-1, pendingPackageExplorerReveal1500);
            pendingPackageExplorerReveal1500 = null;
        }
    }

    private boolean isPackageExplorerSyncEnabled() {
        if (getSite() == null || getSite().getPage() == null) {
            return false;
        }
        IViewPart view = getSite().getPage().findView(JavaUI.ID_PACKAGES);
        return view instanceof IPackagesViewPart packageView && packageView.isLinkingEnabled();
    }

    private void revealInPackageExplorer(IJavaElement javaElement, IClassFile fallback) {
        if (getSite() == null || getSite().getPage() == null) {
            return;
        }
        IViewPart view = getSite().getPage().findView(JavaUI.ID_PACKAGES);
        if (view instanceof IPackagesViewPart packageView && packageView.isLinkingEnabled() && !isPackageExplorerSelection(packageView, javaElement)) {
            ensurePackageExplorerViewShowsMembers(packageView);
            expandPackageExplorerParents(packageView, javaElement);
            packageView.selectAndReveal(javaElement);
            if (fallback != null && !isPackageExplorerSelection(packageView, javaElement)) {
                packageView.selectAndReveal(fallback);
            }
        }
    }

    private void expandPackageExplorerParents(IPackagesViewPart packageView, IJavaElement javaElement) {
        IJavaElement parent = javaElement.getParent();
        while (parent != null && parent.getElementType() != IJavaElement.CLASS_FILE
                && parent.getElementType() != IJavaElement.COMPILATION_UNIT) {
            parent = parent.getParent();
        }
        if (parent != null) {
            packageView.getTreeViewer().refresh(parent);
            packageView.getTreeViewer().expandToLevel(parent, 1);
        }
    }

    private void ensurePackageExplorerViewShowsMembers(IPackagesViewPart packageView) {
        if (packageView.getTreeViewer().getContentProvider() instanceof StandardJavaElementContentProvider provider
                && !provider.getProvideMembers()) {
            provider.setProvideMembers(true);
            packageView.getTreeViewer().refresh();
        }
    }

    private boolean isPackageExplorerSelection(IPackagesViewPart packageView, Object target) {
        if (!(packageView.getTreeViewer().getSelection() instanceof IStructuredSelection selection)) {
            return false;
        }
        Object selected = selection.getFirstElement();
        if (selected instanceof IJavaElement selectedJavaElement && target instanceof IJavaElement targetElement) {
            return selectedJavaElement.equals(targetElement)
                    || selectedJavaElement.getHandleIdentifier().equals(targetElement.getHandleIdentifier());
        }
        return target != null && target.equals(selected);
    }

    @Override
    public <T> T getAdapter(Class<T> adapter) {
        IJavaElement showInTarget = getShowInTarget();
        if (adapter == IShowInSource.class && showInTarget != null) {
            IShowInSource source = () -> new ShowInContext(getEditorInput(), new StructuredSelection(showInTarget));
            return adapter.cast(source);
        }
        return super.getAdapter(adapter);
    }

    private IJavaElement getShowInTarget() {
        if (selectedElement instanceof IJavaElement javaElement) {
            return javaElement;
        }
        return nestedOpenTarget;
    }

    @Override
    protected void setPartName(String partName) {
        super.setPartName(getPartTitle(partName));
    }

    private String getPartTitle(String title) {
        return title;
    }

    private boolean shouldShowDecompilerInTitle() {
        if (!(getEditorInput() instanceof IClassFileEditorInput in)) {
            return true;
        }
        IClassFile classFile = in.getClassFile();
        if (classFile == null || !classFile.exists()) {
            return true;
        }
        IJavaElement root = classFile.getAncestor(IJavaElement.PACKAGE_FRAGMENT_ROOT);
        if (!(root instanceof IPackageFragmentRoot packageRoot)) {
            return true;
        }
        try {
            return packageRoot.getSourceAttachmentPath() == null;
        } catch (JavaModelException e) {
            return true;
        }
    }

    public void updateTitleImage() {
        Image decompilerTitleImage = resolveDecompilerTitleImage();
        if (!isUsableImage(decompilerTitleImage)) {
            return;
        }

        Image currentTitleImage = getTitleImage();
        if (currentTitleImage != decompilerTitleImage) {
            setTitleImage(decompilerTitleImage);
        }
    }

    private boolean isUsableImage(Image image) {
        return image != null && !image.isDisposed();
    }

    private Image resolveDecompilerTitleImage() {
        if (decompilerType == null || !shouldShowDecompilerInTitle()) {
            return null;
        }
        return JavaDecompilerPlugin.getDecompilerImage(decompilerType);
    }

    @Override
    public void createPartControl(Composite parent) {
        super.createPartControl(parent);
        createLoadingControl();
        IDocument document = getCurrentDocument();
        if (document == null || isBlank(document)) {
            showLoadingPlaceholder();
            Display.getDefault().asyncExec(() -> {
                if (!isEditorControlDisposed()) {
                    refreshContentIfNeeded();
                }
            });
        } else {
            showSource();
        }
    }

    protected JavaDecompilerBufferManager getBufferManager() {
        JavaDecompilerBufferManager manager;
        BufferManager defManager = BufferManager.getDefaultBufferManager();
        if (defManager instanceof JavaDecompilerBufferManager javaDecompilerBufferManager) {
            manager = javaDecompilerBufferManager;
        } else {
            manager = new JavaDecompilerBufferManager(defManager);
        }
        return manager;
    }

    public void notifyPropertiesChange() {
        ReflectionUtils.invokeMethod(this.getViewer(), "fireSelectionChanged", //$NON-NLS-1$
                new Class[] { SelectionChangedEvent.class }, new Object[] {
                        new SelectionChangedEvent((ISelectionProvider) this.getViewer(), new StructuredSelection()) });
    }

    @Override
    public String[] collectContextMenuPreferencePages() {
        String[] inheritedPages = super.collectContextMenuPreferencePages();
        int length = 1;
        String[] result = new String[inheritedPages.length + length];
        result[0] = "io.github.nbauma109.decompiler.Main"; //$NON-NLS-1$
        System.arraycopy(inheritedPages, 0, result, length, inheritedPages.length);
        return result;
    }

    @Override
    protected void createActions() {
        super.createActions();

        setAction(ITextEditorActionConstants.COPY, null);

        final String BUNDLE_FOR_CONSTRUCTED_KEYS = "org.eclipse.ui.texteditor.ConstructedEditorMessages";//$NON-NLS-1$
        ResourceBundle fgBundleForConstructedKeys = ResourceBundle.getBundle(BUNDLE_FOR_CONSTRUCTED_KEYS);
        final IAction copyAction = new Action(fgBundleForConstructedKeys.getString("Editor.Copy.label")) { //$NON-NLS-1$

            @Override
            public void run() {
                ((SourceViewer) JavaDecompilerClassFileEditor.this.getSourceViewer()).getTextWidget().copy();
            }
        };
        copyAction.setActionDefinitionId(IWorkbenchCommandConstants.EDIT_COPY);
        setAction(ITextEditorActionConstants.COPY, copyAction);

        setAction(ITextEditorActionConstants.SELECT_ALL, null);
        final IAction selectAllAction = new Action(fgBundleForConstructedKeys.getString("Editor.SelectAll.label")) { //$NON-NLS-1$

            @Override
            public void run() {
                ((SourceViewer) JavaDecompilerClassFileEditor.this.getSourceViewer()).getTextWidget().selectAll();
            }
        };
        selectAllAction.setActionDefinitionId(IWorkbenchCommandConstants.EDIT_SELECT_ALL);
        setAction(ITextEditorActionConstants.SELECT_ALL, copyAction);

        setAction(ITextEditorActionConstants.FIND, null);
        FindReplaceAction findAction = new FindReplaceAction(fgBundleForConstructedKeys, "Editor.FindReplace.", //$NON-NLS-1$
                this) {

            @Override
            public void run() {
                ReflectionUtils.setFieldValue(this, FIND_TARGET_FIELD,
                        JavaDecompilerClassFileEditor.this.getAdapter(IFindReplaceTarget.class));

                super.run();
            }
        };
        findAction.setHelpContextId(IAbstractTextEditorHelpContextIds.FIND_ACTION);
        findAction.setActionDefinitionId(IWorkbenchCommandConstants.EDIT_FIND_AND_REPLACE);
        setAction(ITextEditorActionConstants.FIND, findAction);

        setAction(ITextEditorActionConstants.FIND_NEXT, null);
        FindNextAction findNextAction = new FindNextAction(fgBundleForConstructedKeys, "Editor.FindNext.", //$NON-NLS-1$
                this, true) {

            @Override
            public void run() {
                ReflectionUtils.setFieldValue(this, FIND_TARGET_FIELD,
                        JavaDecompilerClassFileEditor.this.getAdapter(IFindReplaceTarget.class));

                super.run();
            }
        };
        findNextAction.setHelpContextId(IAbstractTextEditorHelpContextIds.FIND_NEXT_ACTION);
        findNextAction.setActionDefinitionId(IWorkbenchActionDefinitionIds.FIND_NEXT);
        setAction(ITextEditorActionConstants.FIND_NEXT, findNextAction);

        setAction(ITextEditorActionConstants.FIND_PREVIOUS, null);
        FindNextAction findPreviousAction = new FindNextAction(fgBundleForConstructedKeys, "Editor.FindPrevious.", //$NON-NLS-1$
                this, false) {

            @Override
            public void run() {
                ReflectionUtils.setFieldValue(this, FIND_TARGET_FIELD,
                        JavaDecompilerClassFileEditor.this.getAdapter(IFindReplaceTarget.class));

                super.run();
            }
        };
        findPreviousAction.setHelpContextId(IAbstractTextEditorHelpContextIds.FIND_PREVIOUS_ACTION);
        findPreviousAction.setActionDefinitionId(IWorkbenchActionDefinitionIds.FIND_PREVIOUS);
        setAction(ITextEditorActionConstants.FIND_PREVIOUS, findPreviousAction);

        setAction(ITextEditorActionConstants.FIND_INCREMENTAL, null);
        IncrementalFindAction incrementalFindAction = new IncrementalFindAction(fgBundleForConstructedKeys,
                "Editor.FindIncremental.", //$NON-NLS-1$
                this, true) {

            @Override
            public void run() {
                try {
                    Class<?> clazz = Class.forName("org.eclipse.ui.texteditor.IncrementalFindTarget"); //$NON-NLS-1$
                    ReflectionUtils.setFieldValue(this, FIND_TARGET_FIELD,
                            JavaDecompilerClassFileEditor.this.getAdapter(clazz));
                } catch (ClassNotFoundException e) {
                    Logger.debug(e);
                }

                super.run();
            }
        };
        incrementalFindAction.setHelpContextId(IAbstractTextEditorHelpContextIds.FIND_INCREMENTAL_ACTION);
        incrementalFindAction.setActionDefinitionId(IWorkbenchActionDefinitionIds.FIND_INCREMENTAL);
        setAction(ITextEditorActionConstants.FIND_INCREMENTAL, incrementalFindAction);

        setAction(ITextEditorActionConstants.FIND_INCREMENTAL_REVERSE, null);
        IncrementalFindAction incrementalFindReverseAction = new IncrementalFindAction(fgBundleForConstructedKeys,
                "Editor.FindIncrementalReverse.", //$NON-NLS-1$
                this, false) {

            @Override
            public void run() {
                try {
                    Class<?> clazz = Class.forName("org.eclipse.ui.texteditor.IncrementalFindTarget"); //$NON-NLS-1$
                    ReflectionUtils.setFieldValue(this, FIND_TARGET_FIELD,
                            JavaDecompilerClassFileEditor.this.getAdapter(clazz));
                } catch (ClassNotFoundException e) {
                    Logger.debug(e);
                }

                super.run();
            }
        };
        incrementalFindReverseAction
        .setHelpContextId(IAbstractTextEditorHelpContextIds.FIND_INCREMENTAL_REVERSE_ACTION);
        incrementalFindReverseAction.setActionDefinitionId(IWorkbenchActionDefinitionIds.FIND_INCREMENTAL_REVERSE);
        setAction(ITextEditorActionConstants.FIND_INCREMENTAL_REVERSE, incrementalFindReverseAction);

        setAction(ITextEditorActionConstants.GOTO_LINE, null);
        GotoLineAction gotoAction = new GotoLineAction(fgBundleForConstructedKeys, "Editor.GotoLine.", this) { //$NON-NLS-1$

            @Override
            protected ITextEditor getTextEditor() {
                return JavaDecompilerClassFileEditor.this;
            }
        };
        gotoAction.setHelpContextId(IAbstractTextEditorHelpContextIds.GOTO_LINE_ACTION);
        gotoAction.setActionDefinitionId(ITextEditorActionDefinitionIds.LINE_GOTO);
        setAction(ITextEditorActionConstants.GOTO_LINE, gotoAction);

        ReflectionUtils.setFieldValue(this, "fSourceCopyAction", copyAction); //$NON-NLS-1$
        ReflectionUtils.setFieldValue(this, "fSelectAllAction", selectAllAction); //$NON-NLS-1$

        final ActionGroup group = new DecompileActionGroup(this, ITextEditorActionConstants.GROUP_SAVE, true);
        CompositeActionGroup fContextMenuGroup = (CompositeActionGroup) ReflectionUtils.getFieldValue(this,
                "fContextMenuGroup"); //$NON-NLS-1$
        fContextMenuGroup.addGroup(group);
        // the search and open view groups belong to JavaEditor, unlike the context menu group above
        BytecodeSearchActions.install(this, fActionGroups);
    }

    public void showSource() {
        if (sourceShown) {
            return;
        }
        Composite viewerComposite = (Composite) ReflectionUtils.getFieldValue(this, "fViewerComposite"); //$NON-NLS-1$
        if (viewerComposite == null || viewerComposite.isDisposed()) {
            return;
        }
        showTopControl(viewerComposite);
        sourceShown = true;
    }

    protected void showSource(IClassFileEditorInput classFileEditorInput) {
        showSource();
    }

    private void createLoadingControl() {
        if (loadingComposite != null && !loadingComposite.isDisposed()) {
            return;
        }
        try {
            Composite editorParent = (Composite) ReflectionUtils.getFieldValue(this, "fParent"); //$NON-NLS-1$
            if (editorParent == null || editorParent.isDisposed()) {
                return;
            }

            loadingComposite = new Composite(editorParent, SWT.NONE);
            GridLayout layout = new GridLayout(1, false);
            layout.marginWidth = 24;
            layout.marginHeight = 24;
            layout.verticalSpacing = 10;
            loadingComposite.setLayout(layout);

            Label loadingLabel = new Label(loadingComposite, SWT.CENTER);
            loadingLabel.setText("Loading decompiled source..."); //$NON-NLS-1$
            loadingLabel.setLayoutData(new GridData(SWT.CENTER, SWT.END, true, true));

            loadingSpinner = new Canvas(loadingComposite, SWT.DOUBLE_BUFFERED);
            GridData spinnerData = new GridData(SWT.CENTER, SWT.BEGINNING, false, false);
            spinnerData.widthHint = 32;
            spinnerData.heightHint = 32;
            loadingSpinner.setLayoutData(spinnerData);
            loadingSpinner.addPaintListener(this::paintLoadingSpinner);
        } catch (Exception e) {
            Logger.debug(e);
        }
    }

    private void showLoadingPlaceholder() {
        if (loadingComposite == null || loadingComposite.isDisposed()) {
            createLoadingControl();
        }
        showTopControl(loadingComposite);
        sourceShown = false;
        startLoadingSpinner();
    }

    private void showTopControl(Composite topControl) {
        if (topControl == null || topControl.isDisposed()) {
            return;
        }
        try {
            StackLayout stackLayout = (StackLayout) ReflectionUtils.getFieldValue(this, "fStackLayout"); //$NON-NLS-1$
            Composite editorParent = (Composite) ReflectionUtils.getFieldValue(this, "fParent"); //$NON-NLS-1$
            if (stackLayout != null && editorParent != null && !editorParent.isDisposed()) {
                stackLayout.topControl = topControl;
                editorParent.layout();
            }
        } catch (Exception e) {
            Logger.debug(e);
        }
    }

    private boolean isEditorControlDisposed() {
        if (getSourceViewer() == null || getSourceViewer().getTextWidget() == null) {
            return true;
        }
        return getSourceViewer().getTextWidget().isDisposed();
    }

    private void startLoadingSpinner() {
        if (loadingSpinner == null || loadingSpinner.isDisposed()) {
            return;
        }
        Display display = loadingSpinner.getDisplay();
        display.timerExec(0, new Runnable() {
            @Override
            public void run() {
                if (loadingSpinner == null || loadingSpinner.isDisposed() || sourceShown) {
                    return;
                }
                loadingSpinnerFrame = (loadingSpinnerFrame + 1) % 12;
                loadingSpinner.redraw();
                display.timerExec(80, this);
            }
        });
    }

    private void paintLoadingSpinner(PaintEvent event) {
        if (loadingSpinner == null || loadingSpinner.isDisposed()) {
            return;
        }
        Rectangle bounds = loadingSpinner.getClientArea();
        int size = Math.min(bounds.width, bounds.height) - 4;
        int x = (bounds.width - size) / 2;
        int y = (bounds.height - size) / 2;

        event.gc.setAdvanced(true);
        event.gc.setAntialias(SWT.ON);

        for (int i = 0; i < 12; i++) {
            int alpha = 35 + ((i + loadingSpinnerFrame) % 12) * 18;
            event.gc.setAlpha(Math.min(alpha, 255));
            event.gc.setLineWidth(3);
            int startAngle = i * 30;
            event.gc.drawArc(x, y, size, size, startAngle, 18);
        }
        event.gc.setAlpha(255);
    }

    @Override
    public void setTitleImage(Image titleImage) {
        super.setTitleImage(titleImage);
    }
}
