// Tests that type argument inference ignores the initialization qualifier of an enclosing type.

import java.util.List;

public class EnclosingTypesInInferenceNullness {

  interface Sup<T> {}

  interface A<T> extends Sup<T> {}

  interface B<T> extends Sup<T> {}

  class Inner {}

  static <T> List<T> listOf(T t) {
    throw new RuntimeException();
  }

  static <T, S extends A<T>> S make(List<T> t) {
    throw new RuntimeException();
  }

  EnclosingTypesInInferenceNullness() {
    // The enclosing type of `new Inner()` is the type of `this`, which is under initialization.
    var x = listOf(new Inner());
    B<Inner> b = make(x);
  }
}
