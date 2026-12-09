import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

// When the proper lower bound of an inference variable is a type variable U, and the inference
// variable also has a qualifier lower bound, such as @Nullable from a null argument, inference
// instantiates the inference variable to @Nullable U.
public class InferTypeVariableWithNull {
  static <T extends @Nullable Object> T pick(T a, T b) {
    return a;
  }

  static <U extends @Nullable Object> void nullableBound(U u, @NonNull U nn) {
    pick(u, null);
    pick(null, nn);
    @Nullable U a = pick(u, null);
    @Nullable U b = pick(null, nn);
    // :: error: (type.arguments.not.inferred)
    U c = pick(u, null);
    // :: error: (assignment) :: error: (type.arguments.not.inferred)
    @NonNull U d = pick(nn, null);
  }

  static <U extends @NonNull Object> void nonNullBound(U u) {
    pick(u, null);
    @Nullable U a = pick(u, null);
    Object o = pick(u, null);
    // :: error: (assignment) :: error: (type.arguments.not.inferred)
    @NonNull Object p = pick(u, null);
  }
}
