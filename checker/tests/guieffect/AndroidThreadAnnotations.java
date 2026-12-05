import org.checkerframework.checker.guieffect.qual.SafeEffect;
import org.checkerframework.checker.guieffect.qual.UIEffect;

// Android's @MainThread and @UiThread, in the androidx.annotation and android.support.annotation
// packages, state that code runs on the UI thread.  The GUI Effect Checker treats each of them like
// @UIEffect on a method and like @UIType on a class.
public class AndroidThreadAnnotations {

  @UIEffect
  static void uiWork() {}

  @androidx.annotation.MainThread
  static void androidxMainThread() {
    uiWork();
  }

  @androidx.annotation.UiThread
  static void androidxUiThread() {
    uiWork();
  }

  @android.support.annotation.MainThread
  static void supportMainThread() {
    uiWork();
  }

  @android.support.annotation.UiThread
  static void supportUiThread() {
    uiWork();
  }

  static void safeCaller() {
    // :: error: [call.ui]
    androidxMainThread();
    // :: error: [call.ui]
    androidxUiThread();
    // :: error: [call.ui]
    supportMainThread();
    // :: error: [call.ui]
    supportUiThread();
  }

  @androidx.annotation.MainThread
  static void uiCaller() {
    androidxMainThread();
    androidxUiThread();
    supportMainThread();
    supportUiThread();
  }

  static class SafeBase {
    void run() {}
  }

  static class AndroidxMainThreadOverride extends SafeBase {
    @Override
    @androidx.annotation.MainThread
    // :: error: [override.effect]
    void run() {}
  }

  static class SupportMainThreadOverride extends SafeBase {
    @Override
    @android.support.annotation.MainThread
    // :: error: [override.effect]
    void run() {}
  }

  @androidx.annotation.UiThread
  static class UiThreadClass {
    void draw() {
      uiWork();
    }

    @SafeEffect
    void log() {
      // :: error: [call.ui]
      uiWork();
    }
  }

  @android.support.annotation.MainThread
  static class MainThreadClass {
    void draw() {
      uiWork();
    }
  }

  static void useClasses(UiThreadClass uiThreadClass, MainThreadClass mainThreadClass) {
    // :: error: [call.ui]
    uiThreadClass.draw();
    uiThreadClass.log();
    // :: error: [call.ui]
    mainThreadClass.draw();
  }
}
