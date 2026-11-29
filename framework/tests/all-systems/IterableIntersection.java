// An enhanced for loop iterates over an expression whose type is a type variable bounded by an
// intersection type, only one of whose bounds is Iterable.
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
}
