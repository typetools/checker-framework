// A's instantiation ignores annotations, because its EQUAL bound comes from a use with an explicit
// annotation; it gets its annotations from `other`.  The ignored position, the type argument of a
// subclass, corresponds to a position in the bound of a wildcard of a different class: an upper
// bound of a superclass, or a lower bound of a subclass.

import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class WildcardBoundOfIgnoredPosition {
  static class Box<T extends @Nullable Object> {}

  static class ExtendsParent<X extends @Nullable Object> {}

  static class ExtendsWrap<A extends @Nullable Object> extends ExtendsParent<ArrayList<A>> {}

  static class SuperParent<X extends @Nullable Object> {}

  static class SuperWrap<A extends @Nullable Object> extends SuperParent<List<A>> {}

  static <A extends @Nullable Object> List<ExtendsWrap<A>> mkExtends(Box<@Nullable A> b, A other) {
    throw new RuntimeException();
  }

  static <A extends @Nullable Object> List<SuperWrap<A>> mkSuper(Box<@Nullable A> b, A other) {
    throw new RuntimeException();
  }

  static <S extends @Nullable Object> S id(S s) {
    return s;
  }

  static <U extends @Nullable Object> void extendsBound(
      Box<@Nullable U> nullableU, @NonNull U nn, @Nullable U nble) {
    List<? extends ExtendsParent<? extends List<@NonNull U>>> r1 = id(mkExtends(nullableU, nn));
    List<? extends ExtendsParent<? extends List<@Nullable U>>> r2 = id(mkExtends(nullableU, nble));
    // :: error: (assignment)
    List<? extends ExtendsParent<? extends List<@NonNull U>>> r3 = id(mkExtends(nullableU, nble));
  }

  static <U extends @Nullable Object> void superBound(
      Box<@Nullable U> nullableU, @NonNull U nn, @Nullable U nble) {
    List<? extends SuperParent<? super ArrayList<@NonNull U>>> r1 = id(mkSuper(nullableU, nn));
    List<? extends SuperParent<? super ArrayList<@Nullable U>>> r2 = id(mkSuper(nullableU, nble));
    // :: error: (assignment)
    List<? extends SuperParent<? super ArrayList<@NonNull U>>> r3 = id(mkSuper(nullableU, nble));
  }
}
