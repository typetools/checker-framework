// File methodhandle.astub annotates `MethodHandle.invoke` with @PolyNull.  Every argument of a call
// to a signature polymorphic method determines the qualifier to which @PolyNull resolves.

import java.lang.invoke.MethodHandle;
import org.checkerframework.checker.nullness.qual.*;

public class SignaturePolymorphicPolyNull {
  void allNonNull(MethodHandle h) throws Throwable {
    @NonNull Object r = h.invoke("a", "b");
  }

  void firstNullable(MethodHandle h, @Nullable String s) throws Throwable {
    @Nullable Object ok = h.invoke(s, "a");
    // :: error: [assignment]
    @NonNull Object bad = h.invoke(s, "a");
  }

  void secondNullable(MethodHandle h, @Nullable String s) throws Throwable {
    @Nullable Object ok = h.invoke("a", s);
    // :: error: [assignment]
    @NonNull Object bad = h.invoke("a", s);
  }
}
