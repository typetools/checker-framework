import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

// Capture conversion of a type with an ignored position in the bound of a wildcard.  B = U comes
// from a use with an explicit annotation, so it ignores annotations, and the bound of the wildcard
// in the result of listOf or listOfN is an ignored position.
public class CaptureOfIgnoredPosition {
  static class Box<T> {}

  static <B extends @Nullable Object> List<? extends B> listOf(Box<@NonNull B> b, B other) {
    throw new RuntimeException();
  }

  static <B extends @Nullable Object> List<? extends B> listOfN(Box<@Nullable B> b, B other) {
    throw new RuntimeException();
  }

  static <E extends @Nullable Object> E get0(List<? extends E> l) {
    throw new RuntimeException();
  }

  static <U extends @Nullable Object> void test(
      Box<@NonNull U> nonNullU, Box<@Nullable U> nullableU, @NonNull U nn, @Nullable U nble) {
    // :: error: (dereference.of.nullable)
    get0(listOf(nonNullU, nble)).toString();
    // TODO: This is a false positive.  Inference instantiates B to U, ignoring annotations, so the
    // upper bound of the wildcard in the result of listOfN is a type whose annotations are ignored.
    // Resolution#resolveWithCapture makes that bound the upper bound of a fresh type variable for
    // the captured wildcard, and the fresh type variable does not record that the annotations of
    // its bound are ignored (see the TODO in InferenceFactory#createFreshTypeVariable), so the
    // checker compares the ignored annotation, @Nullable, as a real annotation.
    // :: error: (dereference.of.nullable)
    get0(listOfN(nullableU, nn)).toString();

    // :: error: (dereference.of.nullable)
    listOf(nonNullU, nble).get(0).toString();
    listOfN(nullableU, nn).get(0).toString();
  }
}
