// The validator does not pair the implicit enclosing type of a wildcard bound with the type
// arguments that the bound tree writes for the inner class.  For example, for the bound
// `@Untainted Inner<Integer>`, the implicit enclosing type is `Outer<T, U>`.

import java.util.List;
import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;

public class ImplicitEnclosingTypeOfAnnotatedBound<T, U> {

  class Inner<V> {}

  List<? extends @Untainted Inner<Integer>> extendsField;

  List<? super @Untainted Inner<Integer>> superField;

  List<? extends @Untainted Inner<Integer>> extendsMethod() {
    throw new Error();
  }

  void parameter(List<? extends @Tainted Inner<Integer>> l) {}
}
