// An annotation on a use of a type parameter within its own bound, such as `@Nullable S` in `S
// extends Box<@Nullable S>`, applies to that use only, not to every use of the type parameter.

import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class AnnotatedRecursiveBound {
  interface Box<T extends @Nullable Object> {
    T get();
  }

  static class NullableUse<S extends Box<@Nullable S>> {
    void m(S s) {
      s.toString();
      // :: error: (dereference.of.nullable)
      s.get().toString();
    }
  }

  static class NonNullUse<S extends @Nullable Box<@NonNull S>> {
    void possiblyNull(S s) {
      // :: error: (dereference.of.nullable)
      s.toString();
    }

    void nonNull(@NonNull S s) {
      s.get().toString();
      s.get().get().toString();
    }
  }
}
