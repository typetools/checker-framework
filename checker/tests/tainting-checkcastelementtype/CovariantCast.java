import java.util.List;
import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;
import org.checkerframework.framework.qual.Covariant;

// Casts whose class has a type argument that is declared @Covariant.
public class CovariantCast {
  @Covariant(0)
  interface View<T> {}

  interface ClassOnly<T> extends View<Class<T>> {
    void set(T value);
  }

  // T appears only within the type argument of Class, which the subtype check ignores, so the
  // value of `v` can be a `ClassOnly<@Untainted String>`.
  void classTypeArgumentOnly(View<Class<@Tainted String>> v) {
    // :: warning: [cast.unsafe]
    ClassOnly<@Tainted String> c = (ClassOnly<@Tainted String>) v;
  }

  interface Shared<T> {}

  interface ClassChild<T> extends Shared<Class<T>> {
    void set(T value);
  }

  // The subtype check compares the invariant type argument of Shared by structural equality, which
  // compares the type argument of Class, so it determines T.
  void invariantClassTypeArgument(Shared<Class<@Untainted String>> s) {
    ClassChild<@Untainted String> c = (ClassChild<@Untainted String>) s;
  }

  interface ClassLowerBoundChild<T> extends Shared<List<? super Class<T>>> {
    void set(T value);
  }

  // Structural equality does not compare the lower bound of a wildcard, so the value of `s` can be
  // a `ClassLowerBoundChild<@Untainted String>`.
  void unsafeClassInWildcardLowerBound(Shared<List<? super Class<@Tainted String>>> s) {
    // :: warning: [cast.unsafe]
    ClassLowerBoundChild<@Tainted String> c = (ClassLowerBoundChild<@Tainted String>) s;
  }
}
