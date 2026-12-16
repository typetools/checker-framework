// Test that the Nullness Checker does not crash when it compares a captured type variable whose
// lower
// bound is a type variable, such as the capture of `? super U`, to a declared type.

import org.checkerframework.checker.nullness.qual.Nullable;

public class CaptureWithTypeVariableLowerBound {

  interface Sink<T extends @Nullable Object> {}

  static class Wrapper<T extends @Nullable Object> implements Sink<T> {
    Wrapper(Sink<T> sink) {}
  }

  static <T extends @Nullable Object> Sink<T> same(Sink<T> sink) {
    throw new Error();
  }

  static <T extends @Nullable Object> Sink<? super T> superOf(Sink<T> sink) {
    throw new Error();
  }

  static <T extends @Nullable Object> Sink<? super T[]> superOfArray(Sink<T> sink) {
    throw new Error();
  }

  <U extends @Nullable Object> void diamond(Sink<? super U> sink) {
    Sink<? super U> s = new Wrapper<>(superOf(sink));
  }

  <U extends @Nullable Object> void methodCall(Sink<? super U> sink) {
    Sink<? super U> s = same(superOf(sink));
  }

  <U extends @Nullable Object> void array(Sink<U> sink) {
    Sink<? super U[]> s = same(superOfArray(sink));
  }

  // The qualifiers still matter.
  void qualifierMismatch(Sink<? super @Nullable String> nullable, Sink<? super String> nonNull) {
    Sink<? super String> ok = same(superOf(nullable));
    // :: error: [argument]
    Sink<? super @Nullable String> bad = same(superOf(nonNull));
  }
}
