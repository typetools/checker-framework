import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

// With -AinvariantArrays, a subtype check of two arrays whose component types are declared types
// of different classes, such as Child<X>[] and Parent<X>[], compares the type arguments of the
// view of the sub component type as the class of the sup component type.  In each call to
// `between`, the complementary bound Child<B>[] <: Parent<X>[] of S, where Parent<X>[] is the
// element type of the second argument, has a type argument B whose instantiation ignores
// annotations, so B's ignored annotation is replaced by X's.
public class IgnoredArrayComponentSubclass {
  static class Box<T extends @Nullable Object> {}

  static class Parent<P extends @Nullable Object> {}

  static class Child<C extends @Nullable Object> extends Parent<C> {}

  // B = String comes from a use with an explicit annotation, and B has no other bound, so the
  // instantiation of B ignores annotations.
  static <B extends @Nullable Object> List<Child<B>[]> listArrOfIgnored(Box<@NonNull B> b) {
    throw new RuntimeException();
  }

  static <S extends @Nullable Object> void between(List<? extends S> a, List<? super S> b) {}

  static void testIgnored(
      Box<@NonNull String> nonNullString,
      List<Parent<@NonNull String>[]> nonNullArrs,
      List<Parent<@Nullable String>[]> nullableArrs) {
    between(listArrOfIgnored(nonNullString), nonNullArrs);
    // B = @Nullable String.
    between(listArrOfIgnored(nonNullString), nullableArrs);
  }

  static void testReal(
      List<Child<@NonNull String>[]> nonNullChildArrs,
      List<Child<@Nullable String>[]> nullableChildArrs,
      List<Parent<@NonNull String>[]> nonNullArrs,
      List<Parent<@Nullable String>[]> nullableArrs) {
    between(nonNullChildArrs, nonNullArrs);
    between(nullableChildArrs, nullableArrs);
    // :: error: (type.arguments.not.inferred)
    between(nullableChildArrs, nonNullArrs);
    // :: error: (type.arguments.not.inferred)
    between(nonNullChildArrs, nullableArrs);
  }
}
