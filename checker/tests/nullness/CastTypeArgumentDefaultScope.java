// Test case: validating a cast type uses the defaults of the lexical scope of the cast, not those
// of the declaration of the cast type nor the checker-wide defaults.

import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.qual.DefaultQualifier;

public class CastTypeArgumentDefaultScope {

  static class Strict<T extends @NonNull Object> {
    class Inner {}
  }

  @DefaultQualifier(Nullable.class)
  @SuppressWarnings("unchecked")
  void nullableDefault(@NonNull Object o) {
    // :: error: [type.argument]
    Object a = (Strict<String>) o;
    // :: error: [type.argument]
    Object b = (@NonNull Strict<String>) o;
    // :: error: [type.argument]
    Object c = (Strict<String>.Inner) o;
    // :: error: [type.argument]
    Object d = (Strict<String>.@NonNull Inner) o;
  }

  @SuppressWarnings("unchecked")
  void nonNullDefault(Object o) {
    Object a = (Strict<String>) o;
    Object b = (@NonNull Strict<String>) o;
    Object c = (Strict<String>.Inner) o;
    Object d = (Strict<String>.@NonNull Inner) o;
  }
}
