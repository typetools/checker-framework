import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

// Casts to a type whose type argument is a wildcard, where the expression type does not determine
// the primary qualifier of the type argument, and the upper bound of the type parameter is not a
// Java subtype of the upper bound of the wildcard.
public class UncheckedWildcardBound {
  interface Shared<T> {}

  // The annotation on T overwrites the qualifier of the type argument, so a Shared<@Nullable X> can
  // be a NullableChild<@NonNull X>.
  interface NullableChild<T> extends Shared<@Nullable T> {}

  interface NullableNumberChild<T extends @NonNull Number> extends Shared<@Nullable T> {}

  void nonNullBound(Shared<@Nullable List<?>> s) {
    NullableChild<? extends @NonNull List<?>> c =
        // :: warning: [cast.unsafe]
        (NullableChild<? extends @NonNull List<?>>) s;
  }

  void declaredBound(Shared<@Nullable Integer> s) {
    NullableNumberChild<? extends @NonNull Integer> c =
        (NullableNumberChild<? extends @NonNull Integer>) s;
  }
}
