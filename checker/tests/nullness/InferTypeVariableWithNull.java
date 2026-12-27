import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

// When the proper lower bound of an inference variable is a type variable U, and the inference
// variable also has a qualifier lower bound, such as @Nullable from a null argument, inference
// instantiates the inference variable to @Nullable U.
public class InferTypeVariableWithNull {
  static <T extends @Nullable Object> T pick(T a, T b) {
    return a;
  }

  // Because the parameter type `@NonNull T` has a primary annotation, inference ignores the primary
  // annotation of the lower bound that the argument gives T.
  static <T extends @Nullable Object> T pickNN(@NonNull T a, T b) {
    return b;
  }

  // Because the type argument `@NonNull T` has a primary annotation, inference ignores the primary
  // annotation of the bound `T = U` that the argument `List<@NonNull U>` gives T.  T has no proper
  // lower bound, so inference instantiates T from that ignored bound.
  static <T extends @Nullable Object> T id2(List<@NonNull T> l, T b) {
    return b;
  }

  static <U extends @Nullable Object> void nullableBound(U u, @NonNull U nn, List<@NonNull U> lnn) {
    pick(u, null);
    pick(null, nn);
    @Nullable U a = pick(u, null);
    @Nullable U b = pick(null, nn);
    // The target type of inference is first the type of `c` without the local-variable default (see
    // InferenceFactory#assignedToVariable).  `@Nullable U` is not a subtype of it, so inference is
    // tried again with the default.
    U c = pick(u, null);
    // :: error: (dereference.of.nullable)
    c.toString();
    U c2 = pick(pick(u, null), u);
    // :: error: (assignment) :: error: (type.arguments.not.inferred)
    @NonNull U d = pick(nn, null);

    // Unlike for `c`, inference succeeds for `g` and `j` without the local-variable default:
    // inference does not check an instantiation that ignores annotations against the target type.
    @Nullable U e = pickNN(nn, null);
    U g = pickNN(nn, null);
    // :: error: (dereference.of.nullable)
    g.toString();
    // :: error: (assignment) :: error: (type.arguments.not.inferred)
    @NonNull U h = pickNN(nn, null);

    @Nullable U i = id2(lnn, null);
    U j = id2(lnn, null);
    // :: error: (dereference.of.nullable)
    j.toString();
    // :: error: (assignment) :: error: (type.arguments.not.inferred)
    @NonNull U k = id2(lnn, null);
  }

  static <U extends @NonNull Object> void nonNullBound(U u) {
    pick(u, null);
    @Nullable U a = pick(u, null);
    Object o = pick(u, null);
    // :: error: (assignment) :: error: (type.arguments.not.inferred)
    @NonNull Object p = pick(u, null);
  }

  static class Fields<U extends @Nullable Object> {
    U f;
    @Nullable U nf;

    Fields(U u) {
      f = u;
    }

    void assign(U u, @NonNull U nn, List<@NonNull U> lnn) {
      nf = pick(u, null);
      // :: error: (assignment) :: error: (type.arguments.not.inferred)
      f = pick(u, null);
      nf = pickNN(nn, null);
      // :: error: (assignment)
      f = pickNN(nn, null);
      nf = id2(lnn, null);
      // :: error: (assignment)
      f = id2(lnn, null);
    }
  }
}
