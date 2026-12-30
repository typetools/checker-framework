// The capture of a wildcard has two upper bounds: the wildcard's bound and the type parameter's
// bound.  Neither bound is a subtype of the other bound in these tests, so the Checker Framework
// must use both.

import java.util.ArrayList;
import java.util.List;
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
}
