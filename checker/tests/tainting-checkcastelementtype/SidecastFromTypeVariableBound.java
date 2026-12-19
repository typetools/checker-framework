import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;

// Sidecasts from a type variable, or an array of one, whose bound is unrelated to the cast type.
public class SidecastFromTypeVariableBound {
  interface Shared<E> {}

  interface A<E> extends Shared<E> {}

  interface B<E> extends Shared<E> {
    void set(E value);
  }

  // A is unrelated to B, but the value of `t` is a `Shared<@Tainted String>`, not a
  // `Shared<@Untainted String>`.
  <T extends Runnable & A<@Tainted String>> void sidecastFromIntersectionBound(T t) {
    // :: warning: [cast.unsafe]
    B<@Untainted String> b = (B<@Untainted String>) t;
    B<@Tainted String> b2 = (B<@Tainted String>) t;
  }

  <T extends Runnable & A<@Tainted String>> void sidecastArrayFromIntersectionBound(T[] a) {
    // :: warning: [cast.unsafe]
    B<@Untainted String>[] b = (B<@Untainted String>[]) a;
    B<@Tainted String>[] b2 = (B<@Tainted String>[]) a;
  }

  <T extends A<@Tainted String>> void sidecastArrayFromBound(T[] a) {
    // :: warning: [cast.unsafe]
    B<@Untainted String>[] b = (B<@Untainted String>[]) a;
    B<@Tainted String>[] b2 = (B<@Tainted String>[]) a;
  }
}
