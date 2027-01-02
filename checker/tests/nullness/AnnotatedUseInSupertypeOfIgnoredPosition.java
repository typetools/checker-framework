// A class declaration annotates the use of a type parameter in its supertype, and that use
// corresponds to an ignored position.

import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class AnnotatedUseInSupertypeOfIgnoredPosition {
  static class Box<T extends @Nullable Object> {}

  interface Parent<X extends @Nullable Object> {}

  static class NullableChild<A extends @Nullable Object> implements Parent<@Nullable A> {}

  static <B extends @Nullable Object> List<Parent<B>> mkParent(Box<@NonNull B> b, B other) {
    throw new RuntimeException();
  }

  static <S extends @Nullable Object> S id(S s) {
    return s;
  }

  static <U extends @Nullable Object> void m(Box<@NonNull U> box, @Nullable U nble) {
    List<? super NullableChild<U>> direct = mkParent(box, nble);
    List<? super NullableChild<@Nullable U>> r1 = id(mkParent(box, nble));
    // `NullableChild<U>` is a subtype of `Parent<@Nullable U>`.
    List<? super NullableChild<U>> r2 = id(mkParent(box, nble));
  }

  interface Parent2<X extends @Nullable Object, Y extends @Nullable Object> {}

  // One use of the type parameter is annotated, and the other is not.
  static class MixedChild<A extends @Nullable Object> implements Parent2<@Nullable A, A> {}

  static <B extends @Nullable Object, C extends @Nullable Object> List<Parent2<B, C>> mkParent2(
      Box<@NonNull B> b, B otherB, Box<@NonNull C> c, C otherC) {
    throw new RuntimeException();
  }

  static <U extends @Nullable Object> void mixedUses(
      Box<@NonNull U> box, @NonNull U nn, @Nullable U nble) {
    List<? super MixedChild<@NonNull U>> r1 = id(mkParent2(box, nble, box, nn));
    // :: error: (type.arguments.not.inferred)
    List<? super MixedChild<@NonNull U>> r2 = id(mkParent2(box, nble, box, nble));
  }
}
