/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/

package io.github.nbauma109.decompiler.search;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.eclipse.jdt.core.IClassFile;
import org.eclipse.jdt.core.IField;
import org.eclipse.jdt.core.IJavaElement;
import org.eclipse.jdt.core.IJavaProject;
import org.eclipse.jdt.core.IMember;
import org.eclipse.jdt.core.IMethod;
import org.eclipse.jdt.core.IOrdinaryClassFile;
import org.eclipse.jdt.core.IPackageFragment;
import org.eclipse.jdt.core.IType;
import org.eclipse.jdt.core.ITypeRoot;
import org.eclipse.jdt.core.JavaModelException;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import io.github.nbauma109.decompiler.util.ClassUtil;
import io.github.nbauma109.decompiler.util.Logger;

/**
 * Finds the members behind a name selected in decompiled source by reading the bytecode of the displayed class and of
 * its nested classes. Used when JDT cannot resolve the selection, typically because the decompiled source does not
 * compile or refers to types that are missing from the build path.
 */
public final class BytecodeMemberLookup {

    public record MemberRef(boolean method, String owner, String name, String descriptor) {
    }

    private BytecodeMemberLookup() {
    }

    /** The identifier surrounding the selection, or {@code null} when the selection is not on one. */
    public static Identifier identifierAt(String source, int offset, int length) {
        if (source == null || offset < 0 || length < 0 || offset + length > source.length()) {
            return null;
        }
        int start = offset;
        while (start > 0 && Character.isJavaIdentifierPart(source.charAt(start - 1))) {
            start--;
        }
        int end = offset;
        while (end < source.length() && Character.isJavaIdentifierPart(source.charAt(end))) {
            end++;
        }
        if (start == end || offset + length > end || !Character.isJavaIdentifierStart(source.charAt(start))) {
            return null;
        }
        return new Identifier(source.substring(start, end), isMethodUse(source, start, end));
    }

    public record Identifier(String name, boolean method) {
    }

    private static boolean isMethodUse(String source, int start, int end) {
        int next = end;
        while (next < source.length() && Character.isWhitespace(source.charAt(next))) {
            next++;
        }
        if (next < source.length() && source.charAt(next) == '(') {
            return true;
        }
        int previous = start - 1;
        while (previous >= 0 && Character.isWhitespace(source.charAt(previous))) {
            previous--;
        }
        return previous > 0 && source.charAt(previous) == ':' && source.charAt(previous - 1) == ':';
    }

    public static List<MemberRef> find(ITypeRoot typeRoot, Identifier identifier) {
        if (!(typeRoot instanceof IClassFile classFile) || identifier == null) {
            return List.of();
        }
        Set<MemberRef> found = new LinkedHashSet<>();
        try {
            for (IClassFile member : classFamily(classFile)) {
                collect(member.getBytes(), identifier, found);
            }
        } catch (JavaModelException | IllegalArgumentException e) {
            Logger.debug(e);
        }
        return new ArrayList<>(found);
    }

    private static List<IClassFile> classFamily(IClassFile classFile) throws JavaModelException {
        IClassFile topLevel = ClassUtil.getTopLevelClassFile(classFile);
        if (topLevel == null) {
            return List.of(classFile);
        }
        List<IClassFile> family = new ArrayList<>();
        family.add(topLevel);
        if (topLevel.getParent() instanceof IPackageFragment fragment) {
            String name = topLevel.getElementName();
            String nestedPrefix = name.substring(0, name.lastIndexOf('.')) + '$';
            for (IOrdinaryClassFile candidate : fragment.getOrdinaryClassFiles()) {
                if (candidate.getElementName().startsWith(nestedPrefix)) {
                    family.add(candidate);
                }
            }
        }
        return family;
    }

    public static void collect(byte[] bytes, Identifier identifier, Set<MemberRef> found) {
        new ClassReader(bytes).accept(new MemberCollector(identifier, found),
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    /** Resolves bytecode references to Java model members; references to unresolvable types are left out. */
    public static IMember[] resolve(IJavaProject project, List<MemberRef> references) {
        Set<IMember> members = new LinkedHashSet<>();
        if (project != null) {
            for (MemberRef reference : references) {
                try {
                    IMember member = resolve(project, reference);
                    if (member != null) {
                        members.add(member);
                    }
                } catch (JavaModelException e) {
                    Logger.debug(e);
                }
            }
        }
        return members.toArray(IMember[]::new);
    }

    private static IMember resolve(IJavaProject project, MemberRef reference) throws JavaModelException {
        String ownerName = reference.owner().replace('/', '.');
        IType owner = project.findType(ownerName);
        if (owner == null) {
            owner = project.findType(ownerName.replace('$', '.'));
        }
        if (owner == null) {
            return null;
        }
        IMember member = declaredMember(owner, reference);
        if (member != null) {
            return member;
        }
        for (IType supertype : owner.newSupertypeHierarchy(null).getAllSupertypes(owner)) {
            member = declaredMember(supertype, reference);
            if (member != null) {
                return member;
            }
        }
        return null;
    }

    private static IMember declaredMember(IType type, MemberRef reference) throws JavaModelException {
        for (IJavaElement child : type.getChildren()) {
            if (reference.method() && child instanceof IMethod method
                    && reference.name().equals(method.getElementName())
                    && ApplicationLibrarySearchParticipant.hasDescriptor(method, reference.descriptor())) {
                return method;
            }
            if (!reference.method() && child instanceof IField field
                    && reference.name().equals(field.getElementName())) {
                return field;
            }
        }
        return null;
    }

    private static final class MemberCollector extends ClassVisitor {

        private final Identifier identifier;
        private final Set<MemberRef> found;
        private String className;

        private MemberCollector(Identifier identifier, Set<MemberRef> found) {
            super(Opcodes.ASM9);
            this.identifier = identifier;
            this.found = found;
        }

        @Override
        public void visit(int version, int access, String name, String signature, String superName,
                String[] interfaces) {
            className = name;
        }

        @Override
        public FieldVisitor visitField(int access, String name, String descriptor, String signature, Object value) {
            add(false, className, name, descriptor);
            return null;
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String descriptor, String signature,
                String[] exceptions) {
            add(true, className, name, descriptor);
            return new MethodVisitor(Opcodes.ASM9) {
                @Override
                public void visitMethodInsn(int opcode, String owner, String method, String desc, boolean isInterface) {
                    add(true, owner, method, desc);
                }

                @Override
                public void visitFieldInsn(int opcode, String owner, String field, String desc) {
                    add(false, owner, field, desc);
                }

                @Override
                public void visitInvokeDynamicInsn(String indyName, String indyDescriptor, Handle bootstrap,
                        Object... arguments) {
                    for (Object argument : arguments) {
                        addHandle(argument);
                    }
                }

                @Override
                public void visitLdcInsn(Object value) {
                    addHandle(value);
                }
            };
        }

        private void addHandle(Object value) {
            if (value instanceof Handle handle) {
                add(handle.getTag() > Opcodes.H_PUTSTATIC, handle.getOwner(), handle.getName(), handle.getDesc());
            }
        }

        private void add(boolean method, String owner, String name, String descriptor) {
            if (method == identifier.method() && identifier.name().equals(name)) {
                found.add(new MemberRef(method, owner, name, descriptor));
            }
        }
    }
}
