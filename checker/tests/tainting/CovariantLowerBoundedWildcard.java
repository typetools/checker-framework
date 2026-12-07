import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;
import org.checkerframework.framework.qual.Covariant;

// A covariant type argument can be widened to the upper bound of a wildcard, which the wildcard
// contains whatever its lower bound.
public class CovariantLowerBoundedWildcard {

  @Covariant(0)
  interface View<T> {}

  interface Box<T> {}

  void covariant(View<@Untainted String> untainted, View<@Tainted String> tainted) {
    View<? super @Tainted String> v1 = untainted;
    View<? super @Tainted String> v2 = tainted;
    View<? super @Untainted String> v3 = untainted;
    View<? super @Untainted String> v4 = tainted;
  }

  void invariant(Box<@Untainted String> untainted, Box<@Tainted String> tainted) {
    // :: error: [assignment]
    Box<? super @Tainted String> b1 = untainted;
    Box<? super @Tainted String> b2 = tainted;
    Box<? super @Untainted String> b3 = untainted;
    Box<? super @Untainted String> b4 = tainted;
  }
}
