import java.util.function.Function;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

// The type of a local variable that is declared as `U local`, for a type variable U, is `@Nullable
// U`, because of the local-variable default.  The target type of inference for its initializer is
// first `U`, without the default (see InferenceFactory#assignedToVariable).  If inference fails
// because the type of the initializer is `@Nullable U`, then inference is tried again with the
// default.
public class InferWithLocalVariableDefault {
  static <T extends @Nullable Object> T id(T t) {
    return t;
  }

  static <T extends @Nullable Object, R extends @Nullable Object> R apply(
      T t, Function<T, R> function) {
    return function.apply(t);
  }

  static <U extends @Nullable Object> void unboundedVariable(@Nullable U nble) {
    U local = id(nble);
    // :: error: (dereference.of.nullable)
    local.toString();
    U nested = id(id(nble));
    U withLambda = apply(nble, x -> x);
    // :: error: (assignment) :: error: (type.arguments.not.inferred)
    @NonNull U nonNull = id(nble);
  }

  static <U extends @NonNull Object> void nonNullBound(@Nullable U nble) {
    U local = id(nble);
    // :: error: (dereference.of.nullable)
    local.toString();
  }

  static class Fields<U extends @Nullable Object> {
    @Nullable U nullableField;

    // The local-variable default does not apply to a return type.
    U returned() {
      // :: error: (return) :: error: (type.arguments.not.inferred)
      return id(nullableField);
    }
  }
}
