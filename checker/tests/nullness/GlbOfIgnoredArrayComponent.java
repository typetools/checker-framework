import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

// The greatest lower bound of an array whose component type ignores its primary annotations and an
// array whose component type does not.  B = U comes from a use with an explicit annotation, so the
// instantiation of B ignores annotations, and it is the component type of B[].  The upper bounds of
// S are B[], which is @Nullable U[], and @NonNull U[].  Their greatest lower bound is @NonNull U[],
// whatever the order of the upper bounds.
public class GlbOfIgnoredArrayComponent {
  static class Box<T> {}

  static <B extends @Nullable Object> List<B[]> listArrOf(Box<@NonNull B> b, B other) {
    throw new RuntimeException();
  }

  static <S extends @Nullable Object> S glb2(List<? super S> a, List<? super S> b) {
    throw new RuntimeException();
  }

  static <U extends @Nullable Object> void test(
      Box<@NonNull U> nonNullU, @Nullable U nble, List<@NonNull U[]> nonNullArrs) {
    glb2(listArrOf(nonNullU, nble), nonNullArrs)[0].toString();
    glb2(nonNullArrs, listArrOf(nonNullU, nble))[0].toString();
  }
}
