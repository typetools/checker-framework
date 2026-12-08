// The element of a `NarrowIntegers<? extends Number>` is an Integer, because the type parameter's
// bound, Integer, is more specific than the wildcard's bound, Number.  So, a loop variable of
// primitive type unboxes the element.

public abstract class EnhancedForWildcardNarrowedBound {
  abstract static class NarrowIntegers<E extends Integer> implements Iterable<E> {}

  void unbox(NarrowIntegers<? extends Number> numbers) {
    for (int x : numbers) {}
  }

  void unboxAndWiden(NarrowIntegers<? extends Number> numbers) {
    for (long x : numbers) {}
  }
}
