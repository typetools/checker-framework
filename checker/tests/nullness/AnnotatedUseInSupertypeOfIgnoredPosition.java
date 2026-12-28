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
    // TODO: This is a false positive.  `NullableChild<U>` is a subtype of `Parent<@Nullable U>`.
    // IgnoredAnnotations#occurrencesMatch copies the annotation of the type argument `U`, rather
    // than that of `@Nullable A` in the declaration of NullableChild.
    // :: error: (type.arguments.not.inferred)
    List<? super NullableChild<U>> r2 = id(mkParent(box, nble));
  }
}
