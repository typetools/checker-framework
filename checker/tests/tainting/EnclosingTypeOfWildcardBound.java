// The validator checks the qualifier on the enclosing type of a wildcard bound, as in
// `? extends @Tainted Outer<String>.Inner<Integer>`, even if the inner class type has type
// arguments.

import java.util.List;
import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;

public class EnclosingTypeOfWildcardBound {

  @Untainted static class Outer<T> {
    class Inner<U> {}

    class NonGenericInner {}
  }

  // :: error: [annotations.on.use]
  List<? extends @Tainted Outer<String>.Inner<Integer>> extendsGenericInner() {
    throw new Error();
  }

  // :: error: [annotations.on.use]
  List<? super @Tainted Outer<String>.Inner<Integer>> superGenericInner() {
    throw new Error();
  }

  // :: error: [annotations.on.use]
  List<? extends @Tainted Outer<String>.NonGenericInner> extendsNonGenericInner() {
    throw new Error();
  }

  // :: error: [annotations.on.use]
  List<? extends @Tainted Outer<String>.Inner<Integer>> field;

  List<? extends @Untainted Outer<String>.Inner<Integer>> okExtendsGenericInner() {
    throw new Error();
  }

  List<? super @Untainted Outer<String>.Inner<Integer>> okSuperGenericInner() {
    throw new Error();
  }
}
