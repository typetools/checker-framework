import org.checkerframework.checker.fenum.qual.Fenum;
import org.checkerframework.framework.qual.Covariant;

// A captured type variable does not contain its upper bound, so the checker must not widen a
// covariant type argument to the upper bound of a captured type variable.
public class CovariantCapturedTypeVariable {

  @Covariant(0)
  interface View<T> {}

  interface Function<A, B> {
    B apply(A a);
  }

  interface Box<T> {
    void covariant(Function<View<@Fenum("B") T>, View<T>> f);

    void direct(Function<@Fenum("B") T, T> f);
  }

  void m(Box<? super @Fenum("A") String> box) {
    // :: error: [return]
    box.covariant(v -> v);
    // :: error: [return]
    box.direct(v -> v);
  }
}
