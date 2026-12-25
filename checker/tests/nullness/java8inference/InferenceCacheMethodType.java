// Type arguments of `apply(n, InferenceCacheMethodType::identity)` are inferred twice for the same
// tree: once with the declared method type, in which `@PolyNull` is unresolved, and once with the
// method type in which `@PolyNull` is resolved to `@Nullable`.  The results differ (`T` is
// `@PolyNull String` and `@Nullable String`, respectively), so the result inferred for one method
// type must not be reused for the other.  With the resolved method type, `Function<@Nullable
// String, @Nullable String>` is a valid target for `identity`.

import java.util.function.Function;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.nullness.qual.PolyNull;

public class InferenceCacheMethodType {

  static <T extends @Nullable Object> T apply(@PolyNull Object o, Function<@PolyNull String, T> f) {
    throw new Error();
  }

  static <W extends @Nullable Object> W identity(W w) {
    return w;
  }

  void use(@Nullable String n) {
    apply(n, InferenceCacheMethodType::identity);
  }
}
