// Test that type argument inference does not crash when it creates a fresh type variable for a
// variable whose qualifier bounds do not cover every qualifier hierarchy.

import org.checkerframework.checker.nullness.qual.Nullable;

public class InferCaptureWithTypeVariableLowerBound {

  interface Sink<T extends @Nullable Object> {}

  static <T extends @Nullable Object> Sink<T> same(Sink<T> sink) {
    throw new Error();
  }

  static <T extends @Nullable Object> Sink<? super T> superOf(Sink<T> sink) {
    throw new Error();
  }

  <U extends @Nullable Object> void nestedCall(Sink<? super U> sink) {
    same(superOf(sink));
  }
}
