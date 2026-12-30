// Test a call to a method with a polymorphic qualifier, where the call is an argument of a generic
// method call.

import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.nullness.qual.PolyNull;

class PolyNullNestedCall {
  static <T> T id(T t) {
    return t;
  }

  static <T> @PolyNull List<T> sameList(@PolyNull List<T> list) {
    return list;
  }

  static <T> @PolyNull T same(@PolyNull T t) {
    return t;
  }

  void nonNullArgument(List<String> list, String s) {
    @NonNull List<String> x = id(sameList(list));
    id(sameList(list)).size();
    id(same(s)).length();
    id(id(sameList(list))).size();
  }

  void nullableArgument(@Nullable List<String> list, @Nullable String s) {
    // :: error: [dereference.of.nullable]
    id(sameList(list)).size();
    // :: error: [dereference.of.nullable]
    id(same(s)).length();
  }

  @PolyNull List<String> polyNullArgument(@PolyNull List<String> list) {
    return id(sameList(list));
  }

  // The `@PolyNull` of `sameList` differs from the `@PolyNull` of this method.
  @PolyNull List<String> otherArgument(@PolyNull List<String> p, @Nullable List<String> list) {
    // :: error: [return] :: error: [type.arguments.not.inferred]
    return id(sameList(list));
  }
}
