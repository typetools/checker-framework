import java.util.List;
import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;
import org.checkerframework.framework.qual.Covariant;

// Casts whose class has a covariant type argument that is an array, when array subtyping is
// invariant.
public class InvariantArrayCast {
  @Covariant(0)
  interface View<T> {}

  interface ArrayChild<E> extends View<E[]> {
    void set(E value);
  }

  // Array components are invariant, so the component of E[] determines E.
  void arrayComponentDetermines(View<@Tainted String[]> v) {
    ArrayChild<@Tainted String> c = (ArrayChild<@Tainted String>) v;
  }

  // The value of `v` is an `ArrayChild<@Tainted String>`.
  void unsafeArrayComponentDiffers(View<@Tainted String[]> v) {
    // :: warning: [cast.unsafe]
    ArrayChild<@Untainted String> c = (ArrayChild<@Untainted String>) v;
  }

  // Structural equality does not compare the lower bound of a wildcard, so the component of E[] does
  // not determine E.
  void unsafeNestedLowerBound(View<List<? super @Untainted String>[]> v) {
    ArrayChild<List<? super @Tainted String>> c =
        // :: warning: [cast.unsafe]
        (ArrayChild<List<? super @Tainted String>>) v;
  }
}
