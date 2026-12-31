import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

// Inference defers the constraint H <: IHolder2<B, B>, where the upper bound of H is an
// intersection type, until it has reduced the other constraints.  One of those can give B an
// instantiation.
// Inference must still require that some bound of the intersection gives B compatible bounds.
public class IntersectionViewInstantiatedVariable {
  interface Box<T extends @Nullable Object> {}

  interface IHolder2<E1 extends @Nullable Object, E2 extends @Nullable Object> {}

  interface NullableNonNull extends IHolder2<@Nullable String, @NonNull String> {}

  interface NonNullNullable extends IHolder2<@NonNull String, @Nullable String> {}

  interface NonNullNonNull extends IHolder2<@NonNull String, @NonNull String> {}

  static <B extends @Nullable Object> void holderFirst(IHolder2<B, B> h, Box<B> b) {}

  static <B extends @Nullable Object> void boxFirst(Box<B> b, IHolder2<B, B> h) {}

  static <H extends NullableNonNull & NonNullNullable> void testNoView(
      H h, Box<@NonNull String> nonNullBox, Box<@Nullable String> nullableBox) {
    // :: error: [type.arguments.not.inferred]
    holderFirst(h, nonNullBox);
    // :: error: [type.arguments.not.inferred]
    boxFirst(nonNullBox, h);
    // :: error: [type.arguments.not.inferred]
    holderFirst(h, nullableBox);
    // :: error: [type.arguments.not.inferred]
    boxFirst(nullableBox, h);
  }

  static <H extends NullableNonNull & NonNullNonNull> void testSecondView(
      H h, Box<@NonNull String> nonNullBox, Box<@Nullable String> nullableBox) {
    holderFirst(h, nonNullBox);
    boxFirst(nonNullBox, h);
    // :: error: [type.arguments.not.inferred]
    holderFirst(h, nullableBox);
    // :: error: [type.arguments.not.inferred]
    boxFirst(nullableBox, h);
  }
}
