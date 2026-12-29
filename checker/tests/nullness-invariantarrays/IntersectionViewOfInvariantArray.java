// The upper bound of H is an intersection type whose components give different views of H as a
// Holder.  Inference views H through a component whose type arguments are consistent with the
// bounds
// of the inference variable B.  With -AinvariantArrays, `@NonNull U[]` is not a subtype of
// `@Nullable U[]`, so if B is `@Nullable U`, then only `@Nullable U[]` is consistent with `?
// extends
// B[]`.

import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class IntersectionViewOfInvariantArray {
  static class Box<T extends @Nullable Object> {}

  interface Holder<E extends @Nullable Object> {}

  interface NonNullArrayHolder<U extends @Nullable Object> extends Holder<@NonNull U[]> {}

  interface NullableArrayHolder<U extends @Nullable Object> extends Holder<@Nullable U[]> {}

  static <B extends @Nullable Object> void takeExtends(Box<B> b, Holder<? extends B[]> h) {}

  static <B extends @Nullable Object> void takeSuper(Box<B> b, Holder<? super B[]> h) {}

  static <U extends @Nullable Object, H extends NonNullArrayHolder<U> & NullableArrayHolder<U>>
      void nonNullFirst(Box<@NonNull U> nonNullU, Box<@Nullable U> nullableU, H h) {
    takeExtends(nonNullU, h);
    takeExtends(nullableU, h);
    takeSuper(nonNullU, h);
    takeSuper(nullableU, h);
  }

  static <U extends @Nullable Object, H extends NullableArrayHolder<U> & NonNullArrayHolder<U>>
      void nullableFirst(Box<@NonNull U> nonNullU, Box<@Nullable U> nullableU, H h) {
    takeExtends(nonNullU, h);
    takeExtends(nullableU, h);
    takeSuper(nonNullU, h);
    takeSuper(nullableU, h);
  }

  interface Holder2<E1 extends @Nullable Object, E2 extends @Nullable Object> {}

  interface NonNullArrayHolder2<U extends @Nullable Object>
      extends Holder2<@NonNull U[], @Nullable U> {}

  interface NullableArrayHolder2<U extends @Nullable Object>
      extends Holder2<@Nullable U[], @Nullable U> {}

  static <B extends @Nullable Object> void takeRepeated(Holder2<? extends B[], B> h) {}

  // B has no bounds other than those that the view of H gives it, and those that the first
  // component
  // gives it conflict with one another.
  static <U extends @Nullable Object, H extends NonNullArrayHolder2<U> & NullableArrayHolder2<U>>
      void repeatedVariable(H h) {
    takeRepeated(h);
  }
}
