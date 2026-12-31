import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

// The upper bound of T is a use of U that has a primary annotation.  That annotation determines
// the qualifier of the use, so a lower qualifier bound on T implies no qualifier bound on U.
public class InferAnnotatedUpperBoundUse {
  static <U extends @Nullable Object, T extends @Nullable U> T[] f(T t, U[] us) {
    throw new RuntimeException();
  }

  static void test(@Nullable String ns, @NonNull String[] us) {
    // U = @NonNull String and T = @Nullable String.
    @Nullable String[] out = f(ns, us);
  }
}
