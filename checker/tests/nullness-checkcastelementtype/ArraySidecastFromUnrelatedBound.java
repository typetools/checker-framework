import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

// Casts from a type variable, or an array of one, one of whose bounds is a supertype of the cast
// type and another of whose bounds is unrelated to it.
public class ArraySidecastFromUnrelatedBound {
  interface First {}

  interface Shared<E> {}

  interface A<E> extends Shared<E> {}

  interface Fixed extends First, Shared<@NonNull String> {}

  // The value of `x` is a `Shared<@Nullable String>`, but a Fixed is a `Shared<@NonNull String>`.
  <X extends First & A<@Nullable String>> void conflicting(X x, X[] a, X[][] a2) {
    // :: warning: [cast.unsafe]
    Fixed f = (Fixed) x;
    // :: warning: [cast.unsafe]
    Fixed[] f1 = (Fixed[]) a;
    // :: warning: [cast.unsafe]
    Fixed[][] f2 = (Fixed[][]) a2;
  }

  <X extends First & A<@NonNull String>> void matching(X x, X[] a, X[][] a2) {
    Fixed f = (Fixed) x;
    Fixed[] f1 = (Fixed[]) a;
    Fixed[][] f2 = (Fixed[][]) a2;
  }
}
