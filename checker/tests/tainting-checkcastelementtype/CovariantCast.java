import java.util.List;
import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;
import org.checkerframework.framework.qual.Covariant;

// Casts whose class has a type argument that is declared @Covariant.
public class CovariantCast {
  @Covariant(0)
  interface View<T> {}

  interface ViewB<T> extends View<T> {
    void set(T value);
  }

  // Every value of type View<? super @Tainted String> has a type argument that is a supertype of
  // @Tainted String, so it is contained by `? super @Tainted String`.
  void wildcardLowerBound(View<? super @Tainted String> v) {
    ViewB<? super @Tainted String> b = (ViewB<? super @Tainted String>) v;
  }

  // The value of `v` can be a `ViewB<@Untainted String>`, which is not a `ViewB<? super @Tainted
  // String>`.
  void unsafeWildcardLowerBound(View<? super @Untainted String> v) {
    // :: warning: [cast.unsafe]
    ViewB<? super @Tainted String> b = (ViewB<? super @Tainted String>) v;
  }

  // The upper bound of the wildcard is the bottom qualifier, so the type argument cannot vary.
  void nestedBottomWildcard(View<@Untainted List<? extends @Untainted String>> v) {
    ViewB<@Untainted List<? extends @Untainted String>> b =
        (ViewB<@Untainted List<? extends @Untainted String>>) v;
  }

  // The value of `v` can be a `ViewB<@Untainted List<? extends @Untainted String>>`.
  void unsafeNestedTopWildcard(View<@Untainted List<? extends @Tainted String>> v) {
    ViewB<@Untainted List<? extends @Tainted String>> b =
        // :: warning: [cast.unsafe]
        (ViewB<@Untainted List<? extends @Tainted String>>) v;
  }

  interface Exact<@Tainted T extends @Tainted Object> extends View<T> {
    void set(T value);
  }

  // The lower bound of the type parameter of Exact excludes @Untainted String, so every Exact that
  // is a View<@Tainted String> is an Exact<@Tainted String>.
  void castToLowerBoundedTypeParameter(View<@Tainted String> v) {
    Exact<@Tainted String> e = (Exact<@Tainted String>) v;
  }

  // The value of `v` can be a `ViewB<@Untainted String>`.
  void unsafeCastToUnboundedTypeParameter(View<@Tainted String> v) {
    // :: warning: [cast.unsafe]
    ViewB<@Tainted String> b = (ViewB<@Tainted String>) v;
  }
}
