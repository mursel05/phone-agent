package dev.mursal.phoneagent;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Bitmap;
import android.hardware.HardwareBuffer;
import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

final class Screenshot {
  private static final int MAX_SIDE = 1568;
  private static final int QUALITY = 80;

  record Image(String jpeg, int width, int height) {}

  private Screenshot() {}

  static Image take(AccessibilityService service, int windowId) throws ScreenService.Refused {
    CountDownLatch finished = new CountDownLatch(1);
    AtomicReference<Bitmap> image = new AtomicReference<>();
    AtomicInteger failure = new AtomicInteger();
    try {
      service.takeScreenshotOfWindow(windowId, service.getMainExecutor(), new AccessibilityService.TakeScreenshotCallback() {
        @Override
        public void onSuccess(AccessibilityService.ScreenshotResult result) {
          try (HardwareBuffer buffer = result.getHardwareBuffer()) {
            Bitmap hardware = Bitmap.wrapHardwareBuffer(buffer, result.getColorSpace());
            if (hardware != null) image.set(hardware.copy(Bitmap.Config.ARGB_8888, false));
          }
          finished.countDown();
        }

        @Override
        public void onFailure(int errorCode) {
          failure.set(errorCode);
          finished.countDown();
        }
      });
      finished.await(5, TimeUnit.SECONDS);
    } catch (SecurityException error) {
      throw new ScreenService.Refused("Screenshots are not allowed yet. Ask the user to turn screen control off and on again.");
    } catch (InterruptedException error) {
      Thread.currentThread().interrupt();
    }
    if (failure.get() == AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW) throw new ScreenService.Refused("This app blocks screenshots.");
    Bitmap taken = image.get();
    if (taken == null) throw new ScreenService.Refused("Android could not take the screenshot. Try again.");
    return encode(taken);
  }

  private static Image encode(Bitmap image) {
    float scale = Math.min(1f, (float) MAX_SIDE / Math.max(image.getWidth(), image.getHeight()));
    Bitmap sized = Bitmap.createScaledBitmap(image, Math.max(1, Math.round(image.getWidth() * scale)), Math.max(1, Math.round(image.getHeight() * scale)), true);
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    sized.compress(Bitmap.CompressFormat.JPEG, QUALITY, bytes);
    return new Image(Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP), sized.getWidth(), sized.getHeight());
  }
}
