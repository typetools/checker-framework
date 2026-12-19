import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.qual.Covariant;

// A use of a type variable that is annotated with an alias of a qualifier of the checker does not
// determine the type variable.
public class CovariantCastAliasedQualifier {
  @Covariant(0)
  interface V<A, B> {}

  interface W<T> extends V<T, @org.jetbrains.annotations.Nullable T> {
    void set(T value);
  }

  // The value of `v` can be a `W<String>`, which is a `V<String, @Nullable String>`.
  void aliasedQualifier(V<@Nullable String, @Nullable String> v) {
    // :: warning: [cast.unsafe]
    W<@Nullable String> w = (W<@Nullable String>) v;
  }
}
