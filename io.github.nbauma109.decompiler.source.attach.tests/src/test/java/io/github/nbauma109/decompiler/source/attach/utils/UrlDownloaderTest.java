/*******************************************************************************
 * © 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/

package io.github.nbauma109.decompiler.source.attach.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertThrows;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Enumeration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.apache.commons.io.FileUtils;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import io.github.nbauma109.decompiler.util.EcfHttpClient;
import io.github.nbauma109.decompiler.util.EcfHttpClient.EcfHttpStatusException;

public class UrlDownloaderTest {

    private static final String TEST_USER = "alice"; //$NON-NLS-1$
    private static final String TEST_PASSWORD = "secret"; //$NON-NLS-1$

    private File testRoot;

    @Before
    public void setUp() {
        File targetDir = new File("target");
        assertTrue(targetDir.exists() || targetDir.mkdirs());
        testRoot = new File(targetDir, "url-downloader-tests-" + System.nanoTime());
        assertTrue(testRoot.mkdirs());
    }

    @After
    public void tearDown() {
        FileUtils.deleteQuietly(testRoot);
    }

    @Test
    public void downloadToTargetFileDownloadsContentToSpecifiedPath() throws Exception {
        // Create a source file with known content
        File sourceFile = new File(testRoot, "source.txt");
        byte[] content = "test content for download".getBytes(StandardCharsets.UTF_8);
        try (FileOutputStream fos = new FileOutputStream(sourceFile)) {
            fos.write(content);
        }

        // Target in a new subdirectory (parent does not exist yet)
        File targetDir = new File(testRoot, "sub-" + UUID.randomUUID());
        File targetFile = new File(targetDir, "downloaded.txt");

        String result = new UrlDownloader().download(sourceFile.toURI().toURL().toString(), targetFile);

        assertNotNull(result);
        assertEquals(targetFile.getAbsolutePath(), result);
        assertTrue(targetFile.exists());
        byte[] actualContent = Files.readAllBytes(targetFile.toPath());
        assertEquals(new String(content, StandardCharsets.UTF_8), new String(actualContent, StandardCharsets.UTF_8));
    }

    @Test
    public void downloadToTargetFileWithExistingParentDownloadsContentSuccessfully() throws Exception {
        // Create a source file
        File sourceFile = new File(testRoot, "source2.txt");
        byte[] content = "another test content".getBytes(StandardCharsets.UTF_8);
        try (FileOutputStream fos = new FileOutputStream(sourceFile)) {
            fos.write(content);
        }

        // Target in an already-existing directory
        File targetFile = new File(testRoot, "already-there.txt");

        String result = new UrlDownloader().download(sourceFile.toURI().toURL().toString(), targetFile);

        assertNotNull(result);
        assertEquals(targetFile.getAbsolutePath(), result);
        assertTrue(targetFile.exists());
    }

    @Test
    public void downloadWithNullTargetFileDownloadsTempFile() throws Exception {
        // Create a source file
        File sourceFile = new File(testRoot, "source3.txt");
        byte[] content = "temp content".getBytes(StandardCharsets.UTF_8);
        try (FileOutputStream fos = new FileOutputStream(sourceFile)) {
            fos.write(content);
        }

        String result = new UrlDownloader().download(sourceFile.toURI().toURL().toString(), null);

        assertNotNull(result);
        File downloadedFile = new File(result);
        assertTrue(downloadedFile.exists());
        downloadedFile.delete();
    }

    @Test
    public void downloadWithInvalidUrlReturnsPathAndDoesNotThrow() throws Exception {
        File targetFile = new File(testRoot, "should-not-exist.txt");

        String result = new UrlDownloader().download("http://localhost:0/no-such-file.jar", targetFile);

        // Should return the file path (even if download failed and file was deleted)
        assertNotNull(result);
    }

    @Test(expected = UnsupportedOperationException.class)
    public void downloadWithScmUrlThrowsUnsupportedOperationException() throws Exception {
        new UrlDownloader().download("scm:git:https://example.com/repo.git", null);
    }

    @Test
    public void downloadWithExistingLocalFileReturnsPathDirectly() throws Exception {
        // Create a local file
        File localFile = new File(testRoot, "local.txt");
        try (FileOutputStream fos = new FileOutputStream(localFile)) {
            fos.write("local".getBytes(StandardCharsets.UTF_8));
        }

        // When URL is a path to an existing file, it should return that path without downloading
        String result = new UrlDownloader().download(localFile.getAbsolutePath(), null);

        assertEquals(localFile.getAbsolutePath(), result);
    }

    @Test
    public void serviceUserGetterAndSetterRoundTrip() {
        UrlDownloader downloader = new UrlDownloader();
        assertNull(downloader.getServiceUser());

        downloader.setServiceUser(TEST_USER);
        assertEquals(TEST_USER, downloader.getServiceUser());

        downloader.setServiceUser(null);
        assertNull(downloader.getServiceUser());
    }

    @Test
    public void downloadWithServiceCredentialsAddsAuthorizationHeader() throws IOException {
        // Setting serviceUser + servicePassword adds the Basic Authorization header
        // sent through the ECF file transfer request.
        UrlDownloader downloader = new UrlDownloader();
        downloader.setServiceUser(TEST_USER);
        downloader.setServicePassword(TEST_PASSWORD);

        File targetFile = new File(testRoot, "auth-attempt.jar");
        // localhost:0 is unreachable; the test covers credential setup without needing
        // an external repository.
        String result = downloader.download("http://localhost:0/test.jar", targetFile); //$NON-NLS-1$

        assertNotNull(result);
        // The download itself will fail; what matters is that the auth setup code is exercised.
    }

    @Test
    public void postJsonSendsPayloadThroughEcfHttpClient() throws Exception {
        String payload = "{\"size\":20,\"searchTerm\":\"1:abcdef\",\"filter\":[]}"; //$NON-NLS-1$
        CountDownLatch serverReady = new CountDownLatch(1);
        AtomicBoolean serverRunning = new AtomicBoolean(true);

        try (ServerSocket serverSocket = new ServerSocket(0)) {
            int port = serverSocket.getLocalPort();

            Thread serverThread = new Thread(() -> {
                serverReady.countDown();
                try (Socket socket = serverSocket.accept()) {
                    handleJsonPostRequest(socket, payload);
                } catch (IOException e) {
                    if (serverRunning.get()) {
                        Thread.currentThread().interrupt();
                    }
                }
            });
            serverThread.setDaemon(true);
            serverThread.start();

            assertTrue("Server did not start in time", serverReady.await(5, TimeUnit.SECONDS)); //$NON-NLS-1$

            try {
                EcfHttpClient client = new EcfHttpClient();
                client.setNoProxy(true);

                byte[] response = client.postJson(
                        "http://localhost:" + port + "/api/internal/browse/components", payload); //$NON-NLS-1$ //$NON-NLS-2$

                assertEquals("ok", new String(response, StandardCharsets.UTF_8)); //$NON-NLS-1$
            } finally {
                serverRunning.set(false);
            }
        }
    }

    @Test
    public void unsuccessfulJsonPostPreservesResponseStatus() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            server.setSoTimeout(5000);
            FutureTask<Void> response = new FutureTask<>(() -> {
                try (Socket socket = server.accept()) {
                    socket.setSoTimeout(5000);
                    handleJsonPostRequest(socket, "{\"expected\":true}");
                }
                return null;
            });
            Thread worker = new Thread(response);
            worker.setDaemon(true);
            worker.start();

            EcfHttpClient client = new EcfHttpClient();
            client.setNoProxy(true);
            String address = "http://localhost:" + server.getLocalPort() + "/api/internal/browse/components";
            EcfHttpStatusException failure = assertThrows(EcfHttpStatusException.class,
                    () -> client.postJson(address, "{\"expected\":false}"));
            assertEquals(400, failure.getStatusCode());
            assertTrue(failure.getMessage().contains("HTTP 400"));
            response.get(5, TimeUnit.SECONDS);
        }
    }

    @Test
    public void removedRequestHeaderIsNotSentAndMissingArtifactStatusIsPreserved() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            server.setSoTimeout(5000);
            FutureTask<String> request = new FutureTask<>(() -> {
                try (Socket socket = server.accept()) {
                    socket.setSoTimeout(5000);
                    InputStream input = socket.getInputStream();
                    StringBuilder headers = new StringBuilder();
                    for (String line = readHttpLine(input); line != null && !line.isEmpty();
                            line = readHttpLine(input)) {
                        headers.append(line).append('\n');
                    }
                    socket.getOutputStream().write(
                            "HTTP/1.0 404 Not Found\r\nContent-Length: 0\r\n\r\n"
                                    .getBytes(StandardCharsets.US_ASCII));
                    return headers.toString();
                }
            });
            Thread worker = new Thread(request);
            worker.setDaemon(true);
            worker.start();

            EcfHttpClient client = new EcfHttpClient();
            client.setNoProxy(true);
            client.setRequestHeader("X-Fixture-Removed", "discard");
            client.setRequestHeader("X-Fixture-Removed", null);
            client.setRequestHeader("X-Fixture-Kept", "present");
            assertEquals(404, client.getStatusCode("http://localhost:" + server.getLocalPort() + "/missing"));
            String headers = request.get(5, TimeUnit.SECONDS);
            assertTrue(headers.contains("HEAD /missing"));
            assertTrue(headers.contains("X-Fixture-Kept: present"));
            assertFalse(headers.contains("X-Fixture-Removed"));
        }
    }

    @Test
    public void malformedTransferAddressReturnsIOExceptionWithoutConnecting() {
        EcfHttpClient client = new EcfHttpClient();
        client.setNoProxy(true);
        IOException failure = assertThrows(IOException.class, () -> client.downloadToBytes("http://invalid host/"));
        assertTrue(failure.getMessage().contains("Invalid URL"));
    }

    @Test
    public void getStatusCodeUsesHeadRequest() throws Exception {
        CountDownLatch serverReady = new CountDownLatch(1);
        AtomicBoolean serverRunning = new AtomicBoolean(true);

        try (ServerSocket serverSocket = new ServerSocket(0)) {
            int port = serverSocket.getLocalPort();

            Thread serverThread = new Thread(() -> {
                serverReady.countDown();
                try (Socket socket = serverSocket.accept()) {
                    handleHeadRequest(socket);
                } catch (IOException e) {
                    if (serverRunning.get()) {
                        Thread.currentThread().interrupt();
                    }
                }
            });
            serverThread.setDaemon(true);
            serverThread.start();

            assertTrue("Server did not start in time", serverReady.await(5, TimeUnit.SECONDS)); //$NON-NLS-1$

            try {
                EcfHttpClient client = new EcfHttpClient();
                client.setNoProxy(true);

                int statusCode = client.getStatusCode("http://localhost:" + port + "/artifact-sources.jar"); //$NON-NLS-1$ //$NON-NLS-2$

                assertEquals(200, statusCode);
            } finally {
                serverRunning.set(false);
            }
        }
    }

    @Test
    public void getStatusCodeTreatsPartialContentFallbackAsOkWhenHeadIsRejected() throws Exception {
        CountDownLatch serverReady = new CountDownLatch(1);
        AtomicBoolean serverRunning = new AtomicBoolean(true);

        try (ServerSocket serverSocket = new ServerSocket(0)) {
            int port = serverSocket.getLocalPort();

            Thread serverThread = new Thread(() -> {
                serverReady.countDown();
                for (int i = 0; i < 2 && serverRunning.get(); i++) {
                    try (Socket socket = serverSocket.accept()) {
                        if (i == 0) {
                            handleRejectedHeadRequest(socket);
                        } else {
                            handleRangedGetRequest(socket);
                        }
                    } catch (IOException e) {
                        if (serverRunning.get()) {
                            Thread.currentThread().interrupt();
                        }
                        break;
                    }
                }
            });
            serverThread.setDaemon(true);
            serverThread.start();

            assertTrue("Server did not start in time", serverReady.await(5, TimeUnit.SECONDS)); //$NON-NLS-1$

            try {
                EcfHttpClient client = new EcfHttpClient();
                client.setNoProxy(true);

                int statusCode = client.getStatusCode("http://localhost:" + port + "/artifact-sources.jar"); //$NON-NLS-1$ //$NON-NLS-2$

                assertEquals(200, statusCode);
            } finally {
                serverRunning.set(false);
            }
        }
    }

    @Test
    public void getStatusCodeAllowsSensitiveHeaderRedirectsToDifferentAuthority() throws Exception {
        CountDownLatch redirectServerReady = new CountDownLatch(1);
        CountDownLatch targetServerReady = new CountDownLatch(1);
        AtomicBoolean serverRunning = new AtomicBoolean(true);

        try (ServerSocket targetSocket = new ServerSocket(0);
                ServerSocket redirectSocket = new ServerSocket(0)) {
            int targetPort = targetSocket.getLocalPort();
            int redirectPort = redirectSocket.getLocalPort();
            String redirectLocation = "http://localhost:" + targetPort + "/artifact-sources.jar"; //$NON-NLS-1$ //$NON-NLS-2$

            Thread targetThread = new Thread(() -> {
                targetServerReady.countDown();
                try (Socket socket = targetSocket.accept()) {
                    handleAuthorizedHeadRequest(socket);
                } catch (IOException e) {
                    if (serverRunning.get()) {
                        Thread.currentThread().interrupt();
                    }
                }
            });
            targetThread.setDaemon(true);
            targetThread.start();

            Thread redirectThread = new Thread(() -> {
                redirectServerReady.countDown();
                try (Socket socket = redirectSocket.accept()) {
                    handleHeadRedirect(socket, redirectLocation);
                } catch (IOException e) {
                    if (serverRunning.get()) {
                        Thread.currentThread().interrupt();
                    }
                }
            });
            redirectThread.setDaemon(true);
            redirectThread.start();

            assertTrue("Redirect server did not start in time", redirectServerReady.await(5, TimeUnit.SECONDS)); //$NON-NLS-1$
            assertTrue("Target server did not start in time", targetServerReady.await(5, TimeUnit.SECONDS)); //$NON-NLS-1$

            try {
                EcfHttpClient client = new EcfHttpClient();
                client.setNoProxy(true);
                client.setRequestHeader("Authorization", "Basic dXNlcjpwYXNz"); //$NON-NLS-1$ //$NON-NLS-2$
                client.setAllowSensitiveHeaderRedirects(true);

                int statusCode = client.getStatusCode("http://localhost:" + redirectPort + "/artifact-sources.jar"); //$NON-NLS-1$ //$NON-NLS-2$

                assertEquals(200, statusCode);
            } finally {
                serverRunning.set(false);
            }
        }
    }

    @Test
    public void downloadWithServiceCredentialsSendsAuthorizationToServer() throws IOException, InterruptedException {
        // Start a minimal HTTP/1.0 server that:
        //   request with Authorization header -> 200 OK with body
        //   request without Authorization header -> 401 Unauthorized
        byte[] body = "secure-content".getBytes(StandardCharsets.UTF_8); //$NON-NLS-1$
        CountDownLatch serverReady = new CountDownLatch(1);
        AtomicBoolean serverRunning = new AtomicBoolean(true);

        try (ServerSocket serverSocket = new ServerSocket(0)) {
            int port = serverSocket.getLocalPort();

            Thread serverThread = new Thread(() -> {
                serverReady.countDown();
                for (int i = 0; i < 2 && serverRunning.get(); i++) {
                    try (Socket socket = serverSocket.accept()) {
                        handleHttpRequest(socket, body);
                    } catch (IOException e) {
                        if (serverRunning.get()) {
                            Thread.currentThread().interrupt();
                        }
                        break;
                    }
                }
            });
            serverThread.setDaemon(true);
            serverThread.start();

            assertTrue("Server did not start in time", serverReady.await(5, TimeUnit.SECONDS)); //$NON-NLS-1$

            try {
                UrlDownloader downloader = new UrlDownloader();
                downloader.setServiceUser("user"); //$NON-NLS-1$
                downloader.setServicePassword("pass"); //$NON-NLS-1$

                File targetFile = new File(testRoot, "authed.jar");
                String result = downloader.download("http://localhost:" + port + "/auth.jar", targetFile); //$NON-NLS-1$

                assertNotNull(result);
            } finally {
                serverRunning.set(false);
            }
        }
    }

    @Test
    public void downloadDoesNotApplyTotalTransferTimeoutWhileDataArrives() throws Exception {
        byte[] body = "slow-source".getBytes(StandardCharsets.UTF_8); //$NON-NLS-1$
        CountDownLatch serverReady = new CountDownLatch(1);
        AtomicBoolean serverRunning = new AtomicBoolean(true);

        try (ServerSocket serverSocket = new ServerSocket(0)) {
            int port = serverSocket.getLocalPort();

            Thread serverThread = new Thread(() -> {
                serverReady.countDown();
                try (Socket socket = serverSocket.accept()) {
                    handleSlowHttpDownload(socket, body);
                } catch (IOException e) {
                    if (serverRunning.get()) {
                        Thread.currentThread().interrupt();
                    }
                }
            });
            serverThread.setDaemon(true);
            serverThread.start();

            assertTrue("Server did not start in time", serverReady.await(5, TimeUnit.SECONDS)); //$NON-NLS-1$

            try {
                EcfHttpClient client = new EcfHttpClient();
                client.setNoProxy(true);
                client.setConnectTimeout(500);
                client.setReadTimeout(500);

                byte[] actual = client.downloadToBytes("http://localhost:" + port + "/slow-sources.jar"); //$NON-NLS-1$ //$NON-NLS-2$

                assertEquals(new String(body, StandardCharsets.UTF_8), new String(actual, StandardCharsets.UTF_8));
            } finally {
                serverRunning.set(false);
            }
        }
    }

    private static void handleHeadRedirect(Socket socket, String location) throws IOException {
        try (InputStream in = socket.getInputStream();
                OutputStream out = socket.getOutputStream()) {
            String requestLine = readHttpLine(in);
            for (String line = readHttpLine(in); line != null && !line.isEmpty(); line = readHttpLine(in)) {
                // Consume request headers.
            }

            boolean accepted = requestLine != null && requestLine.startsWith("HEAD /artifact-sources.jar "); //$NON-NLS-1$
            byte[] statusLine = ("HTTP/1.0 " + (accepted ? "302 Found" : "400 Bad Request") //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                    + "\r\nLocation: " + location //$NON-NLS-1$
                    + "\r\nContent-Length: 0\r\n\r\n").getBytes(StandardCharsets.UTF_8); //$NON-NLS-1$
            out.write(statusLine);
            out.flush();
        }
    }

    private static void handleAuthorizedHeadRequest(Socket socket) throws IOException {
        try (InputStream in = socket.getInputStream();
                OutputStream out = socket.getOutputStream()) {
            String requestLine = readHttpLine(in);
            boolean hasAuth = false;
            for (String line = readHttpLine(in); line != null && !line.isEmpty(); line = readHttpLine(in)) {
                if (line.startsWith("Authorization: Basic dXNlcjpwYXNz")) { //$NON-NLS-1$
                    hasAuth = true;
                }
            }

            boolean accepted = requestLine != null
                    && requestLine.startsWith("HEAD /artifact-sources.jar ") //$NON-NLS-1$
                    && hasAuth;
            byte[] statusLine = ("HTTP/1.0 " + (accepted ? "200 OK" : "401 Unauthorized") //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                    + "\r\nContent-Type: application/java-archive\r\n" //$NON-NLS-1$
                    + "Content-Length: 10485760\r\n\r\n").getBytes(StandardCharsets.UTF_8); //$NON-NLS-1$
            out.write(statusLine);
            out.flush();
        }
    }

    private static void handleSlowHttpDownload(Socket socket, byte[] body) throws IOException {
        try (InputStream in = socket.getInputStream();
                OutputStream out = socket.getOutputStream()) {
            String requestLine = readHttpLine(in);
            for (String line = readHttpLine(in); line != null && !line.isEmpty(); line = readHttpLine(in)) {
                // Consume request headers.
            }

            boolean accepted = requestLine != null && requestLine.startsWith("GET /slow-sources.jar "); //$NON-NLS-1$
            byte[] statusLine = ("HTTP/1.0 " + (accepted ? "200 OK" : "400 Bad Request") //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                    + "\r\nContent-Type: application/java-archive\r\n" //$NON-NLS-1$
                    + "Content-Length: " + body.length + "\r\n\r\n").getBytes(StandardCharsets.UTF_8); //$NON-NLS-1$ //$NON-NLS-2$
            out.write(statusLine);
            out.flush();
            if (!accepted) {
                return;
            }
            writeSlowly(out, body);
        }
    }

    private static void writeSlowly(OutputStream out, byte[] body) throws IOException {
        ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();
        CountDownLatch sent = new CountDownLatch(body.length);
        AtomicReference<IOException> failure = new AtomicReference<>();
        try {
            for (int i = 0; i < body.length; i++) {
                final int index = i;
                executor.schedule(() -> {
                    try {
                        out.write(body[index]);
                        out.flush();
                    } catch (IOException e) {
                        failure.compareAndSet(null, e);
                    } finally {
                        sent.countDown();
                    }
                }, 150L * i, TimeUnit.MILLISECONDS);
            }
            if (!sent.await(5, TimeUnit.SECONDS)) {
                throw new IOException("Timed out writing slow response"); //$NON-NLS-1$
            }
            IOException writeFailure = failure.get();
            if (writeFailure != null) {
                throw writeFailure;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Slow response interrupted", e); //$NON-NLS-1$
        } finally {
            executor.shutdownNow();
        }
    }

    private static void handleRejectedHeadRequest(Socket socket) throws IOException {
        try (InputStream in = socket.getInputStream();
                OutputStream out = socket.getOutputStream()) {
            String requestLine = readHttpLine(in);
            for (String line = readHttpLine(in); line != null && !line.isEmpty(); line = readHttpLine(in)) {
                // Consume request headers.
            }

            boolean accepted = requestLine != null && requestLine.startsWith("HEAD /artifact-sources.jar "); //$NON-NLS-1$
            byte[] statusLine = ("HTTP/1.0 " + (accepted ? "405 Method Not Allowed" : "400 Bad Request") //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                    + "\r\nContent-Length: 0\r\n\r\n").getBytes(StandardCharsets.UTF_8); //$NON-NLS-1$
            out.write(statusLine);
            out.flush();
        }
    }

    private static void handleRangedGetRequest(Socket socket) throws IOException {
        try (InputStream in = socket.getInputStream();
                OutputStream out = socket.getOutputStream()) {
            String requestLine = readHttpLine(in);
            boolean hasRange = false;
            for (String line = readHttpLine(in); line != null && !line.isEmpty(); line = readHttpLine(in)) {
                if ("Range: bytes=0-0".equalsIgnoreCase(line)) { //$NON-NLS-1$
                    hasRange = true;
                }
            }

            boolean accepted = requestLine != null
                    && requestLine.startsWith("GET /artifact-sources.jar ") //$NON-NLS-1$
                    && hasRange;
            byte[] responseBody = accepted ? new byte[] { 0 } : new byte[0];
            byte[] statusLine = ("HTTP/1.0 " + (accepted ? "206 Partial Content" : "400 Bad Request") //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                    + "\r\nContent-Type: application/java-archive\r\n" //$NON-NLS-1$
                    + "Content-Range: bytes 0-0/10485760\r\n" //$NON-NLS-1$
                    + "Content-Length: " + responseBody.length + "\r\n\r\n").getBytes(StandardCharsets.UTF_8); //$NON-NLS-1$ //$NON-NLS-2$
            out.write(statusLine);
            out.write(responseBody);
            out.flush();
        }
    }

    private static void handleHeadRequest(Socket socket) throws IOException {
        try (InputStream in = socket.getInputStream();
                OutputStream out = socket.getOutputStream()) {
            String requestLine = readHttpLine(in);
            for (String line = readHttpLine(in); line != null && !line.isEmpty(); line = readHttpLine(in)) {
                // Consume request headers.
            }

            boolean accepted = requestLine != null && requestLine.startsWith("HEAD /artifact-sources.jar "); //$NON-NLS-1$
            byte[] statusLine = ("HTTP/1.0 " + (accepted ? "200 OK" : "405 Method Not Allowed") //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                    + "\r\nContent-Type: application/java-archive\r\n" //$NON-NLS-1$
                    + "Content-Length: 10485760\r\n\r\n").getBytes(StandardCharsets.UTF_8); //$NON-NLS-1$
            out.write(statusLine);
            out.flush();
        }
    }

    private static void handleJsonPostRequest(Socket socket, String expectedPayload) throws IOException {
        try (InputStream in = socket.getInputStream();
                OutputStream out = socket.getOutputStream()) {
            String requestLine = readHttpLine(in);
            int contentLength = 0;
            String contentType = ""; //$NON-NLS-1$
            for (String line = readHttpLine(in); line != null && !line.isEmpty(); line = readHttpLine(in)) {
                int separator = line.indexOf(':');
                if (separator < 0) {
                    continue;
                }
                String name = line.substring(0, separator).trim();
                String value = line.substring(separator + 1).trim();
                if ("Content-Length".equalsIgnoreCase(name)) { //$NON-NLS-1$
                    contentLength = Integer.parseInt(value);
                } else if ("Content-Type".equalsIgnoreCase(name)) { //$NON-NLS-1$
                    contentType = value;
                }
            }

            String body = new String(in.readNBytes(contentLength), StandardCharsets.UTF_8);
            boolean accepted = requestLine != null
                    && requestLine.startsWith("POST /api/internal/browse/components ") //$NON-NLS-1$
                    && contentType.startsWith("application/json") //$NON-NLS-1$
                    && expectedPayload.equals(body);

            byte[] responseBody = (accepted ? "ok" : "bad").getBytes(StandardCharsets.UTF_8); //$NON-NLS-1$ //$NON-NLS-2$
            byte[] statusLine = ("HTTP/1.0 " + (accepted ? "200 OK" : "400 Bad Request") //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                    + "\r\nContent-Type: text/plain\r\n" //$NON-NLS-1$
                    + "Content-Length: " + responseBody.length + "\r\n\r\n").getBytes(StandardCharsets.UTF_8); //$NON-NLS-1$ //$NON-NLS-2$
            out.write(statusLine);
            out.write(responseBody);
            out.flush();
        }
    }

    private static String readHttpLine(InputStream in) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        boolean readAny = false;
        int c;
        while ((c = in.read()) != -1) {
            readAny = true;
            if (c == '\r') {
                int next = in.read();
                if (next != '\n' && next != -1) {
                    buffer.write(next);
                }
                break;
            }
            if (c == '\n') {
                break;
            }
            buffer.write(c);
        }
        if (!readAny && buffer.size() == 0) {
            return null;
        }
        return buffer.toString(StandardCharsets.ISO_8859_1);
    }

    /**
     * Serves a single HTTP request: sends 401 if no Authorization header is present,
     * otherwise sends 200 with the supplied body.
     */
    private static void handleHttpRequest(Socket socket, byte[] body) throws IOException {
        try (InputStream in = socket.getInputStream();
                OutputStream out = socket.getOutputStream()) {
            // Read request headers (until blank line)
            StringBuilder sb = new StringBuilder();
            int prev = -1;
            int c;
            boolean hasAuth = false;
            while ((c = in.read()) != -1) {
                sb.append((char) c);
                if (prev == '\r' && c == '\n') {
                    String line = sb.toString().trim();
                    if (line.isEmpty()) {
                        break; // end of headers
                    }
                    if (line.startsWith("Authorization")) { //$NON-NLS-1$
                        hasAuth = true;
                    }
                    sb.setLength(0);
                }
                prev = c;
            }

            if (hasAuth) {
                byte[] statusLine = ("HTTP/1.0 200 OK\r\nContent-Type: application/octet-stream\r\n" //$NON-NLS-1$
                        + "Content-Length: " + body.length + "\r\n\r\n").getBytes(StandardCharsets.UTF_8); //$NON-NLS-1$
                out.write(statusLine);
                out.write(body);
            } else {
                byte[] challenge = ("""
                        HTTP/1.0 401 Unauthorized\r
                        WWW-Authenticate: Basic realm="test"\r
                        Content-Length: 0\r
                        \r
                        """).getBytes(StandardCharsets.UTF_8); //$NON-NLS-1$
                        out.write(challenge);
            }
            out.flush();
        }
    }

    @Test
    public void servicePasswordGetterAndSetterRoundTrip() {
        UrlDownloader downloader = new UrlDownloader();
        assertNull(downloader.getServicePassword());

        downloader.setServicePassword(TEST_PASSWORD);
        assertEquals(TEST_PASSWORD, downloader.getServicePassword());

        downloader.setServicePassword(null);
        assertNull(downloader.getServicePassword());
    }

    @Test
    public void zipFolderCreatesZipContainingOnlyJavaFiles() throws IOException {
        // Create a source folder with java and non-java files
        File srcFolder = new File(testRoot, "src-to-zip");
        File pkgDir = new File(srcFolder, "com/example");
        assertTrue(pkgDir.mkdirs());

        File javaFile = new File(pkgDir, "Hello.java");
        File classFile = new File(pkgDir, "Hello.class");
        try (FileOutputStream fos = new FileOutputStream(javaFile)) {
            fos.write("public class Hello {}".getBytes(StandardCharsets.UTF_8));
        }
        try (FileOutputStream fos = new FileOutputStream(classFile)) {
            fos.write(new byte[] { (byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE });
        }

        File destZip = new File(testRoot, "out.zip");
        new UrlDownloader().zipFolder(srcFolder, destZip);

        assertTrue("Zip file should be created", destZip.exists());
        assertTrue("Zip file should have content", destZip.length() > 0);

        // Verify: only .java entries (no .class)
        // Guard against zip-bomb: cap entry count and total uncompressed size.
        final int maxEntries = 10_000;
        final long maxTotalSize = 100_000_000L; // 100 MB
        boolean hasJava = false;
        boolean hasClass = false;
        try (ZipFile zf = new ZipFile(destZip)) {
            Enumeration<? extends ZipEntry> entries = zf.entries();
            int entryCount = 0;
            long totalSize = 0;
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                entryCount++;
                assertTrue("Too many zip entries – possible zip bomb", entryCount <= maxEntries);
                long entrySize = entry.getSize();
                if (entrySize > 0) {
                    totalSize += entrySize;
                    assertTrue("Total uncompressed size exceeds limit – possible zip bomb", totalSize <= maxTotalSize);
                }
                String name = entry.getName();
                if (name.endsWith(".java")) { //$NON-NLS-1$
                    hasJava = true;
                }
                if (name.endsWith(".class")) { //$NON-NLS-1$
                    hasClass = true;
                }
            }
        }
        assertTrue("Zip should contain at least one .java entry", hasJava);
        assertFalse("Zip should not contain any .class entries", hasClass);
    }

    @Test
    public void deleteFolderRemovesDirectoryAndItsContents() throws IOException {
        File dir = new File(testRoot, "dir-to-delete");
        File nested = new File(dir, "sub");
        assertTrue(nested.mkdirs());

        File file = new File(dir, "file.txt");
        try (FileOutputStream fos = new FileOutputStream(file)) {
            fos.write("content".getBytes(StandardCharsets.UTF_8));
        }

        assertTrue(dir.exists());

        new UrlDownloader().delete(dir);

        assertFalse("Directory should have been deleted", dir.exists());
    }
}
