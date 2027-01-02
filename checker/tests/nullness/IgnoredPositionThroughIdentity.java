import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

// The use `Box<@Nullable A>` instantiates A, ignoring its annotations, before inference reduces the
// constraint that the assignment context gives the result of `id`.  That constraint still bounds
// the annotation of A.
public class IgnoredPositionThroughIdentity {
  static class Box<T extends @Nullable Object> {}

  static <A extends @Nullable Object> List<A> mkList(Box<@Nullable A> b, A other) {
    throw new RuntimeException();
  }

  static <S extends @Nullable Object> S id(S s) {
    return s;
  }

  static <U extends @Nullable Object> void nullableTarget(
      Box<@Nullable U> nullableU, @NonNull U nn) {
    List<@Nullable U> direct = mkList(nullableU, nn);
    List<@Nullable U> throughId = id(mkList(nullableU, nn));
  }

  static <U extends @Nullable Object> void nonNullTarget(
      Box<@Nullable U> nullableU, @Nullable U nble) {
    // :: error: (type.arguments.not.inferred)
    List<@NonNull U> direct = mkList(nullableU, nble);
    // :: error: (type.arguments.not.inferred)
    List<@NonNull U> throughId = id(mkList(nullableU, nble));
  }
}
