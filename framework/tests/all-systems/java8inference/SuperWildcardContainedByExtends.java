// Test case for the containment constraint `? super S' <= ? extends T'`, which JLS 18.2.3 reduces
// to `Object = T'`.  The constraint does not relate `S'` and `T'`.

import java.util.List;

public class SuperWildcardContainedByExtends {

  static <T extends Number> List<List<? super T>> listOfSuper(T t) {
    throw new AssertionError();
  }

  // In some type systems, the default qualifier of `Object` is not the top qualifier.
  @SuppressWarnings({"assignment", "type.arguments.not.inferred"}) // `? super T` might be top
  static void extendsObject(Integer i) {
    List<? extends List<? extends Object>> list = listOfSuper(i);
  }
}
