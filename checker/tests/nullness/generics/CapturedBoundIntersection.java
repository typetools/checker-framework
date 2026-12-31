// The capture of a wildcard has two upper bounds: the wildcard's bound and the type parameter's
// bound.  Neither bound is a subtype of the other bound in these tests, so the Checker Framework
// must use both.

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public abstract class CapturedBoundIntersection {

  abstract static class Box<T extends List<@NonNull Number>> {
    abstract T get();
  }

  abstract void unboundedArgument(Box<? extends ArrayList<?>> box);

  void useBounds(Box<? extends ArrayList<?>> box) {
    ArrayList<?> arrayList = box.get();
    box.get().ensureCapacity(22);
  }

  // :: error: [type.argument]
  abstract void nullableArgument(Box<? extends ArrayList<@Nullable Number>> box);

  // The bound of the type parameter is @NonNull, so the captured type variable is @NonNull.
  abstract void nullableList(Box<? extends @Nullable ArrayList<?>> box);

  interface Two<A, B> {}

  static class Both<A, B> implements Two<A, B> {}

  abstract static class Holder<T extends Two<Number, @NonNull String>> {
    abstract T get();
  }

  void assignTypeArguments(Holder<? extends Both<?, @NonNull String>> holder) {
    Two<?, @NonNull String> nonNullTwo = holder.get();
    // :: error: [assignment]
    Two<?, @Nullable String> nullableTwo = holder.get();
  }

  // The second type argument of `Both` conflicts with the bound of the type parameter.
  // :: error: [type.argument]
  abstract void conflictingArgument(Holder<? extends Both<?, @Nullable String>> holder);

  static <E> E identity(E e) {
    return e;
  }

  static <L extends List<?>> L identityList(L list) {
    return list;
  }

  static <E> List<E> identityElement(List<E> list) {
    return list;
  }

  static <E> E first(List<E> list) {
    return list.get(0);
  }

  static <B> B second(Two<?, B> two) {
    throw new Error();
  }

  // The inferred type argument is the captured type variable or its bound, which must be a subtype
  // of itself.
  void inferCapturedType(Box<? extends ArrayList<?>> box) {
    identity(box.get()).ensureCapacity(22);
    identityList(box.get()).ensureCapacity(22);
    Objects.requireNonNull(box.get()).ensureCapacity(22);
    Optional.of(box.get()).get().ensureCapacity(22);
  }

  // Inference must view the captured type variable as a `List` or a `Two`.
  void inferTypeArgument(
      Box<? extends ArrayList<?>> box, Holder<? extends Both<?, @NonNull String>> holder) {
    List<?> list = identityElement(box.get());
    List<?> list2 = identityElement(identity(box.get()));
    List<?> list3 = new ArrayList<>(box.get());
    // The bound of the type parameter `T` of `Box` is `List<@NonNull Number>`.
    first(box.get()).toString();
    second(holder.get()).toString();
    // :: error: [argument] :: error: [type.arguments.not.inferred]
    CapturedBoundIntersection.<@Nullable String>takeTwo(identity(holder.get()));
  }

  static <B> void takeTwo(Two<?, B> two) {}
}
