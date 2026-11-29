import org.checkerframework.checker.nullness.qual.Nullable;

// The element type of an iterable whose type is bounded by an intersection type is that of its
// Iterable bound.
public class IterableIntersection {
  interface Marker {}

  abstract static class NullableItems implements Iterable<@Nullable String> {}

  abstract static class NonNullItems implements Iterable<String> {}

  <T extends NullableItems & Marker> void nullableElements(T items) {
    for (String s : items) {
      // :: error: (dereference.of.nullable)
      s.toString();
    }
  }

  <T extends Marker & Iterable<String>> void nonNullElements(T items) {
    for (String s : items) {
      s.toString();
    }
  }

  <T extends NonNullItems & Marker> void nonNullElementsFirstBound(T items) {
    for (String s : items) {
      s.toString();
    }
  }
}
