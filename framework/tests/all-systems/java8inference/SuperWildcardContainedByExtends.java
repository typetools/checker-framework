// Test case for the containment constraints `? super S' <= ? extends T'` and `? <= ? extends T'`.
// Each constraint relates `T'` to the declared bound of the type parameter that corresponds to the
// wildcard.  The first constraint does not relate `S'` and `T'`.

import java.util.List;

public class SuperWildcardContainedByExtends {

  static class NumberBox<N extends Number> {}

  static class Pair<A, N extends Number> {}

  static <T extends Number> List<List<? super T>> listOfSuper(T t) {
    throw new AssertionError();
  }

  static <T extends Integer> List<NumberBox<? super T>> listOfSuperBox(T t) {
    throw new AssertionError();
  }

  static <T> List<Pair<T, ?>> listOfPair(T t) {
    throw new AssertionError();
  }

  static <U> void consumeLists(List<? extends List<? extends U>> list) {}

  static <U extends Number> void consumeBoxes(List<? extends NumberBox<? extends U>> list) {}

  static <U extends Number> void consumePairs(List<? extends Pair<?, ? extends U>> list) {}

  // In some type systems, the default qualifier of `Object` is not the top qualifier.
  @SuppressWarnings({"assignment", "type.arguments.not.inferred"}) // `? super T` might be top
  static void extendsObject(Integer i) {
    List<? extends List<? extends Object>> list = listOfSuper(i);
  }

  static void extendsDeclaredBound(Integer i) {
    List<? extends NumberBox<? extends Number>> list = listOfSuperBox(i);
    List<? extends Pair<?, ? extends Number>> pairs = listOfPair(i);
  }

  static void extendsInferenceVariable(Integer i) {
    consumeLists(listOfSuper(i));
    consumeBoxes(listOfSuperBox(i));
    consumePairs(listOfPair(i));
  }
}
