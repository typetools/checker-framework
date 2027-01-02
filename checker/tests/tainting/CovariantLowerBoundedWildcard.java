import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;
import org.checkerframework.framework.qual.Covariant;

// Covariance lets the checker widen a type argument to the upper bound of a wildcard, and the
// wildcard contains its upper bound regardless of its lower bound.
public class CovariantLowerBoundedWildcard {

  @Covariant(0)
  interface View<T> {}

  interface Box<T> {}

  void covariant(View<@Untainted String> untainted, View<@Tainted String> tainted) {
    View<? super @Tainted String> v1 = untainted;
    View<? super @Tainted String> v2 = tainted;
    View<? super @Untainted String> v3 = untainted;
    View<? super @Untainted String> v4 = tainted;
    // :: error: [assignment]
    View<? extends @Untainted String> e = tainted;
  }

  void invariant(Box<@Untainted String> untainted, Box<@Tainted String> tainted) {
    // :: error: [assignment]
    Box<? super @Tainted String> b1 = untainted;
    Box<? super @Tainted String> b2 = tainted;
    Box<? super @Untainted String> b3 = untainted;
    Box<? super @Untainted String> b4 = tainted;
  }

  @Covariant(0)
  interface Pair<A, B> {}

  // The first type argument is covariant and the second is invariant.  The result of the covariant
  // comparison must not be reused for the structurally equal invariant comparison.
  void mixed(Pair<@Untainted String, @Untainted String> p) {
    // :: error: [assignment]
    Pair<? super @Tainted String, ? super @Tainted String> q = p;
  }

  void mixedInvariantFirst(Pair<@Untainted String, @Untainted String> p) {
    // :: error: [assignment]
    Pair<@Untainted String, ? super @Tainted String> q = p;
    Pair<? super @Tainted String, @Untainted String> r = p;
  }

  // The checker compares the same pair of type arguments covariantly in the first slot and
  // invariantly in the second slot.  The result for the first slot does not apply to the second.
  void sameArgumentsInBothSlots(Pair<@Untainted String, @Untainted String> untainted) {
    // :: error: [assignment]
    Pair<? super @Tainted String, ? super @Tainted String> p1 = untainted;
    Pair<? super @Tainted String, ? super @Untainted String> p2 = untainted;
  }

  interface Function<A, B> {
    B apply(A a);
  }

  interface Source<T> {
    void toTainted(Function<View<T>, View<@Tainted T>> f);

    void fromTainted(Function<View<@Tainted T>, View<T>> f);

    void fromUntainted(Function<View<@Untainted T>, View<T>> f);
  }

  // Unlike a wildcard, a captured type variable does not contain its upper bound.
  void capturedTypeVariable(Source<? super @Untainted String> source) {
    source.toTainted(v -> v);
    // :: error: [return]
    source.fromTainted(v -> v);
    source.fromUntainted(v -> v);
  }
}
