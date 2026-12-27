// The validator checks the qualifier on the enclosing type of an array component type, as in
// `@Tainted Outer<String>.Inner<Integer>[]`, even if the inner class type has type arguments.

import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;

public class EnclosingTypeOfArrayComponent {

  @Untainted static class Outer<T> {
    class Inner<U> {}

    class NonGenericInner {}

    Inner<Integer>[] implicitEnclosingType() {
      throw new Error();
    }
  }

  // :: error: [annotations.on.use]
  @Tainted Outer<String>.Inner<Integer>[] genericInner() {
    throw new Error();
  }

  // :: error: [annotations.on.use]
  @Tainted Outer<String>.NonGenericInner[] nonGenericInner() {
    throw new Error();
  }

  @Untainted Outer<String>.Inner<Integer>[] okGenericInner() {
    throw new Error();
  }
}
