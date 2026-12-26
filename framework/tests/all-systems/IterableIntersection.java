// An enhanced for loop iterates over an expression whose type is, or is a type variable bounded by,
// an intersection type, only one of whose bounds is Iterable.
public class IterableIntersection {
  interface Marker {}

  abstract static class Items implements Iterable<String> {}

  <T extends Items & Marker> void typeVariable(T items) {
    for (String s : items) {}
  }

  <T extends Marker & Iterable<String>> void iterableNotFirst(T items) {
    for (String s : items) {}
  }

  void cast(Object o) {
    for (String s : (Items & Marker) o) {}
  }

  interface ItemsSource<T extends Iterable<String>> {
    T get();
  }

  void capturedWildcard(ItemsSource<? extends Marker> source) {
    for (String s : source.get()) {}
  }

  interface MarkerSource<T extends Marker> {
    T get();
  }

  // The upper bound of the captured wildcard is `U & Marker`, whose Iterable bound is a type
  // variable.
  <U extends Iterable<String>> void capturedWildcardTypeVariableBound(
      MarkerSource<? extends U> source) {
    for (String s : source.get()) {}
  }

  interface Other {}

  // The capture is `U & Marker`, and the erasure of `U` is `Other`, which is not Iterable.
  <U extends Other & Iterable<String>> void capturedTypeVariable(MarkerSource<? extends U> source) {
    for (String s : source.get()) {}
  }
}
