/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.source.attach.utils;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.eclipse.ecf.filetransfer.IncomingFileTransferException;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import io.github.nbauma109.decompiler.util.EcfHttpClient;

public class EcfHttpClientFileTest {

    private static final byte[] CONTENT = "downloaded source".getBytes(StandardCharsets.UTF_8);

    @Rule
    public TemporaryFolder directory = new TemporaryFolder();

    @Test
    public void successfulDownloadReplacesExistingFileAndRemovesTemporaryFile() throws IOException {
        File output = directory.newFile("sources.jar");
        Files.writeString(output.toPath(), "old content");

        new RecordingClient(false).downloadToFile("http://localhost/source", output);

        assertArrayEquals(CONTENT, Files.readAllBytes(output.toPath()));
        assertEquals(1, directory.getRoot().list().length);
    }

    @Test
    public void failedDownloadPreservesExistingFileAndRemovesTemporaryFile() throws IOException {
        File output = directory.newFile("sources.jar");
        byte[] oldContent = "old content".getBytes(StandardCharsets.UTF_8);
        Files.write(output.toPath(), oldContent);

        IOException failure = assertThrows(IOException.class,
                () -> new RecordingClient(true).downloadToFile("http://localhost/source", output));

        assertEquals("Interrupted transfer", failure.getMessage());
        assertArrayEquals(oldContent, Files.readAllBytes(output.toPath()));
        assertEquals(1, directory.getRoot().list().length);
    }

    @Test
    public void failedDownloadDoesNotPublishPartialNewFile() {
        File output = new File(directory.getRoot(), "sources.jar");

        assertThrows(IOException.class,
                () -> new RecordingClient(true).downloadToFile("http://localhost/source", output));

        assertFalse(output.exists());
        assertEquals(0, directory.getRoot().list().length);
    }

    @Test
    public void parentFilePreventsCreatingDestinationDirectory() throws IOException {
        File parent = directory.newFile("not-a-directory");
        File output = new File(parent, "nested/sources.jar");

        IOException failure = assertThrows(IOException.class,
                () -> new RecordingClient(false).downloadToFile("http://localhost/source", output));

        assertTrue(failure.getMessage().startsWith("Failed to create directory"));
        assertFalse(output.exists());
    }

    @Test
    public void byteDownloadReturnsCompleteContentAndPropagatesFailure() throws IOException {
        assertArrayEquals(CONTENT, new RecordingClient(false).downloadToBytes("http://localhost/source"));
        assertThrows(IOException.class, () -> new RecordingClient(true).downloadToBytes("http://localhost/source"));
    }

    @Test
    public void transferFailuresKeepTheHttpStatusWhenThereIsOne() throws Exception {
        Method toIOException = EcfHttpClient.class.getDeclaredMethod("toIOException", String.class, Exception.class);
        toIOException.setAccessible(true);
        EcfHttpClient client = new EcfHttpClient();

        Object transfer = toIOException.invoke(client, "Download failed",
                new IncomingFileTransferException("not found", 404));
        Object other = toIOException.invoke(client, "Download failed", new IllegalStateException("broken"));

        assertEquals(404, ((EcfHttpClient.EcfHttpStatusException) transfer).getStatusCode());
        assertEquals("Download failed: broken", ((IOException) other).getMessage());
        assertFalse(other instanceof EcfHttpClient.EcfHttpStatusException);
    }

    private static final class RecordingClient extends EcfHttpClient {
        private final boolean fail;

        private RecordingClient(boolean fail) {
            this.fail = fail;
        }

        @Override
        public void downloadToStream(String url, OutputStream output) throws IOException {
            output.write(CONTENT);
            if (fail) {
                throw new IOException("Interrupted transfer");
            }
        }
    }
}
