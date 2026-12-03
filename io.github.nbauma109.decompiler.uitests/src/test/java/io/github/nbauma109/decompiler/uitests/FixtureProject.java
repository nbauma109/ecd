/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.uitests;


import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.apache.commons.io.FileUtils;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IProjectDescription;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.Path;
import org.eclipse.jdt.core.IClassFile;
import org.eclipse.jdt.core.IClasspathEntry;
import org.eclipse.jdt.core.IJavaProject;
import org.eclipse.jdt.core.IPackageFragmentRoot;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.launching.JavaRuntime;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * A Java project whose only library is a generated jar without source. {@code pkg.Missing} is referenced by the jar but
 * absent from it, so JDT cannot resolve the names that depend on it.
 */
final class FixtureProject implements AutoCloseable {

    private static final String OBJECT = "java/lang/Object";
    private static final String BASE = "pkg/Base";
    private static final String SUB = "pkg/Sub";
    private static final String MISSING = "pkg/Missing";

    private final File directory;
    private final IProject project;
    private final IPackageFragmentRoot jarRoot;

    private FixtureProject(File directory, IProject project, IPackageFragmentRoot jarRoot) {
        this.directory = directory;
        this.project = project;
        this.jarRoot = jarRoot;
    }

    static FixtureProject create(String name) throws CoreException, IOException {
        File directory = Files.createTempDirectory(name).toFile();
        File jar = new File(directory, name + ".jar");
        writeJar(jar);
        IProject project = ResourcesPlugin.getWorkspace().getRoot().getProject(name);
        project.create(null);
        project.open(null);
        IProjectDescription description = project.getDescription();
        description.setNatureIds(new String[] { JavaCore.NATURE_ID });
        project.setDescription(description, null);
        IJavaProject javaProject = JavaCore.create(project);
        IClasspathEntry library = JavaCore.newLibraryEntry(new Path(jar.getAbsolutePath()), null, null);
        javaProject.setRawClasspath(
                new IClasspathEntry[] { JavaRuntime.getDefaultJREContainerEntry(), library }, null);
        return new FixtureProject(directory, project, javaProject.getPackageFragmentRoot(jar.getAbsolutePath()));
    }

    IClassFile classFile(String simpleName) {
        return jarRoot.getPackageFragment("pkg").getOrdinaryClassFile(simpleName + ".class");
    }

    String jarName() {
        return jarRoot.getElementName();
    }

    @Override
    public void close() throws CoreException {
        project.delete(true, true, null);
        // best effort: Windows keeps jars locked while JDT still caches them
        FileUtils.deleteQuietly(directory);
    }

    private static void writeJar(File jar) throws IOException {
        try (OutputStream file = Files.newOutputStream(jar.toPath());
                JarOutputStream output = new JarOutputStream(file)) {
            add(output, BASE, base());
            add(output, SUB, finish(type(SUB, BASE)));
            add(output, "pkg/User", user());
            add(output, "pkg/Caller", caller());
            add(output, "pkg/Broken", broken());
            add(output, "pkg/Both", both());
        }
    }

    private static void add(JarOutputStream output, String name, byte[] bytes) throws IOException {
        output.putNextEntry(new JarEntry(name + ".class"));
        output.write(bytes);
        output.closeEntry();
    }

    private static ClassWriter type(String name, String superName) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, superName, null);
        MethodVisitor constructor = begin(writer, Opcodes.ACC_PUBLIC, "<init>", "()V");
        constructor.visitVarInsn(Opcodes.ALOAD, 0);
        constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, superName, "<init>", "()V", false);
        end(constructor);
        return writer;
    }

    private static byte[] finish(ClassWriter writer) {
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static MethodVisitor begin(ClassWriter writer, int access, String name, String descriptor) {
        MethodVisitor method = writer.visitMethod(access, name, descriptor, null, null);
        method.visitCode();
        return method;
    }

    private static void end(MethodVisitor method) {
        method.visitInsn(Opcodes.RETURN);
        method.visitMaxs(0, 0);
        method.visitEnd();
    }

    private static byte[] base() {
        ClassWriter writer = type(BASE, OBJECT);
        writer.visitField(Opcodes.ACC_PUBLIC, "count", "I", null, null).visitEnd();
        end(begin(writer, Opcodes.ACC_PUBLIC, "help", "()V"));
        end(begin(writer, Opcodes.ACC_PUBLIC, "help", "(I)V"));
        return finish(writer);
    }

    // Reaches both overloads and the field through pkg/Sub, which declares none of them.
    private static byte[] user() {
        ClassWriter writer = type("pkg/User", OBJECT);
        writer.visitField(Opcodes.ACC_PUBLIC, "copy", "I", null, null).visitEnd();
        MethodVisitor method = begin(writer, Opcodes.ACC_PUBLIC, "useNoArgument", "(Lpkg/Sub;)V");
        method.visitVarInsn(Opcodes.ALOAD, 1);
        method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, SUB, "help", "()V", false);
        method.visitVarInsn(Opcodes.ALOAD, 0);
        method.visitVarInsn(Opcodes.ALOAD, 1);
        method.visitFieldInsn(Opcodes.GETFIELD, SUB, "count", "I");
        method.visitFieldInsn(Opcodes.PUTFIELD, "pkg/User", "copy", "I");
        end(method);
        method = begin(writer, Opcodes.ACC_PUBLIC, "useArgument", "(Lpkg/Sub;)V");
        method.visitVarInsn(Opcodes.ALOAD, 1);
        method.visitInsn(Opcodes.ICONST_0);
        method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, SUB, "help", "(I)V", false);
        end(method);
        return finish(writer);
    }

    private static byte[] caller() {
        ClassWriter writer = type("pkg/Caller", OBJECT);
        MethodVisitor method = begin(writer, Opcodes.ACC_PUBLIC, "callTheUser", "(Lpkg/User;Lpkg/Sub;)V");
        method.visitVarInsn(Opcodes.ALOAD, 1);
        method.visitVarInsn(Opcodes.ALOAD, 2);
        method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "pkg/User", "useNoArgument", "(Lpkg/Sub;)V", false);
        end(method);
        return finish(writer);
    }

    private static byte[] broken() {
        ClassWriter writer = type("pkg/Broken", OBJECT);
        writer.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "copy", "I", null, null).visitEnd();
        MethodVisitor method = begin(writer, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "useMissing", "()V");
        method.visitMethodInsn(Opcodes.INVOKESTATIC, MISSING, "gone", "()V", false);
        end(method);
        method = begin(writer, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "readMissing", "()V");
        method.visitFieldInsn(Opcodes.GETSTATIC, MISSING, "flag", "I");
        method.visitFieldInsn(Opcodes.PUTSTATIC, "pkg/Broken", "copy", "I");
        end(method);
        method = begin(writer, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "chain", "()V");
        callHelpOnMissingResult(method, "()V");
        end(method);
        return finish(writer);
    }

    private static byte[] both() {
        ClassWriter writer = type("pkg/Both", OBJECT);
        MethodVisitor method = begin(writer, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "chainBoth", "()V");
        callHelpOnMissingResult(method, "()V");
        callHelpOnMissingResult(method, "(I)V");
        end(method);
        return finish(writer);
    }

    // Missing.make().help(): the receiver's type is only known to the bytecode
    private static void callHelpOnMissingResult(MethodVisitor method, String descriptor) {
        method.visitMethodInsn(Opcodes.INVOKESTATIC, MISSING, "make", "()Lpkg/Base;", false);
        if ("(I)V".equals(descriptor)) {
            method.visitInsn(Opcodes.ICONST_0);
        }
        method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, BASE, "help", descriptor, false);
    }
}
