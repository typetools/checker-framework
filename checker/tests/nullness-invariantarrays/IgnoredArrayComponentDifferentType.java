import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

// With -AinvariantArrays, a subtype check of two arrays requires their component types to have the
// same qualifiers, even if the component types have different Java types.  In each call to
// `between`, the complementary bound B[] <: X[] of S, where X[] is the element type of the second
// argument, has component types String and either Object or CharSequence.
public class IgnoredArrayComponentDifferentType {
  static class Box<T extends @Nullable Object> {}

  // B = String comes from a use with an explicit annotation, and B has no other bound, so the
  // instantiation of B ignores annotations, and it is the component type of B[].  Inference
  // compares B and X as for equality, so B's ignored annotation is replaced by X's.
  static <B extends @Nullable Object> List<B[]> listArrOfIgnored(Box<@NonNull B> b) {
    throw new RuntimeException();
  }

  // Unlike the instantiation of B in listArrOfIgnored and in IgnoredArrayComponent.java, the
  // instantiation of B here, String, does not ignore annotations:  it takes its annotations from
  // `other`:  the instantiation of B is a supertype of the type of `other`.  The complementary
  // bound holds when B and X have the same annotations, so no instantiation of S exists only when
  // `other` is @Nullable and X is @NonNull.
  static <B extends @Nullable Object> List<B[]> listArrOf(Box<@NonNull B> b, B other) {
    throw new RuntimeException();
  }

  static <S extends @Nullable Object> void between(List<? extends S> a, List<? super S> b) {}

  static void testIgnored(
      Box<@NonNull String> nonNullString,
      List<@NonNull Object[]> nonNullArrs,
      List<@NonNull CharSequence[]> nonNullCharSequenceArrs,
      List<@Nullable Object[]> nullableArrs,
      List<@Nullable CharSequence[]> nullableCharSequenceArrs) {
    between(listArrOfIgnored(nonNullString), nonNullArrs);
    between(listArrOfIgnored(nonNullString), nonNullCharSequenceArrs);
    // B = @Nullable String.
    between(listArrOfIgnored(nonNullString), nullableArrs);
    between(listArrOfIgnored(nonNullString), nullableCharSequenceArrs);
  }

  static void test(
      Box<@NonNull String> nonNullString,
      @NonNull String nn,
      @Nullable String nble,
      List<@Nullable Object[]> nullableArrs,
      List<@NonNull Object[]> nonNullArrs) {
    between(listArrOf(nonNullString, nble), nullableArrs);
    between(listArrOf(nonNullString, nn), nonNullArrs);
    // B = @Nullable String.
    between(listArrOf(nonNullString, nn), nullableArrs);
    // :: error: (type.arguments.not.inferred)
    between(listArrOf(nonNullString, nble), nonNullArrs);
  }
}
