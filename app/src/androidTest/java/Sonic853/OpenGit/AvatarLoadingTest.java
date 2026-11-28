package com.Sonic853.OpenGit;

import android.content.Context;
import android.graphics.Bitmap;
import androidx.test.platform.app.InstrumentationRegistry;
import coil3.SingletonImageLoader;
import coil3.request.CachePolicy;
import coil3.request.Disposable;
import coil3.request.ErrorResult;
import coil3.request.ImageRequest;
import coil3.request.ImageResult;
import coil3.request.SuccessResult;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import static org.junit.Assert.*;

public class AvatarLoadingTest {
    @Test
    public void coilSingletonFetchesAndDecodesAnAvatar() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        Bitmap bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, encoded));
        bitmap.recycle();
        byte[] png = encoded.toByteArray();

        ExecutorService executor = Executors.newSingleThreadExecutor();
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            server.setSoTimeout(45_000);
            Future<String> served = executor.submit(() -> serveAvatar(server, png));
            ArrayBlockingQueue<ImageResult> results = new ArrayBlockingQueue<>(1);
            ImageRequest request = new ImageRequest.Builder(app)
                    .data("http://127.0.0.1:" + server.getLocalPort() + "/avatar.png")
                    .size(16, 16)
                    .memoryCachePolicy(CachePolicy.DISABLED)
                    .diskCachePolicy(CachePolicy.DISABLED)
                    .listener(new ImageRequest.Listener() {
                        @Override public void onSuccess(ImageRequest request, SuccessResult result) {
                            results.offer(result);
                        }

                        @Override public void onError(ImageRequest request, ErrorResult result) {
                            results.offer(result);
                        }
                    })
                    .build();
            Disposable load = SingletonImageLoader.get(app).enqueue(request);
            try {
                ImageResult result = results.poll(45, TimeUnit.SECONDS);
                if (result instanceof ErrorResult error) {
                    throw new AssertionError("Coil did not load the avatar", error.getThrowable());
                }
                assertTrue("Coil did not return a decoded image", result instanceof SuccessResult);
                assertEquals(16, ((SuccessResult) result).getImage().getWidth());
                assertEquals("GET /avatar.png HTTP/1.1", served.get(5, TimeUnit.SECONDS));
            } finally {
                load.dispose();
            }
        } finally {
            executor.shutdownNow();
        }
    }

    private static String serveAvatar(ServerSocket server, byte[] png) throws Exception {
        try (Socket client = server.accept()) {
            client.setSoTimeout(10_000);
            BufferedReader reader = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.US_ASCII));
            String requestLine = reader.readLine();
            String header;
            while ((header = reader.readLine()) != null && !header.isEmpty()) {
                // Read the headers before replying with the fixture.
            }
            OutputStream response = client.getOutputStream();
            response.write(("HTTP/1.1 200 OK\r\nContent-Type: image/png\r\nContent-Length: "
                    + png.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            response.write(png);
            response.flush();
            return requestLine;
        }
    }
}
