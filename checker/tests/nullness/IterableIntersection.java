import org.checkerframework.checker.nullness.qual.Nullable;

// The element type of an iterable whose type is, or is bounded by, an intersection type is that of
// its Iterable bound.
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

  void cast(Object o) {
    for (String s : (NullableItems & Marker) o) {
      // :: error: (dereference.of.nullable)
      s.toString();
    }
  }

  interface NullableItemsSource<T extends Iterable<@Nullable String>> {
    T get();
  }

  // The upper bound of the captured wildcard is `Marker & Iterable<@Nullable String>`.
  void capturedWildcard(NullableItemsSource<? extends Marker> source) {
    for (String s : source.get()) {
      // :: error: (dereference.of.nullable)
      s.toString();
    }
  }

  interface MarkerSource<T extends Marker> {
    T get();
  }

  // The upper bound of the captured wildcard is `U & Marker`, whose Iterable bound is a type
  // variable.
  <U extends Iterable<@Nullable String>> void capturedWildcardTypeVariableBound(
      MarkerSource<? extends U> source) {
    for (String s : source.get()) {
      // :: error: (dereference.of.nullable)
      s.toString();
    }
  }
}
