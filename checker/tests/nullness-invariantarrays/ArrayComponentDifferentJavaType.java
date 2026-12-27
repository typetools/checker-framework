import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

// With -AinvariantArrays, an array whose component type has a different Java type than that of
// another array's component type, as in String[] and Object[], is a subtype of the other array only
// if each component type is a subtype of the other, ignoring Java types.  The comparison includes
// type arguments, and it compares a type variable's lower bound to the supertype's component.  An
// array whose component is an array is not a subtype of an array whose component is not an array,
// because a write could store an array with arbitrary component qualifiers.
public class ArrayComponentDifferentJavaType {

  static void declared(
      @NonNull String[] nonNullStrings,
      @Nullable String[] nullableStrings,
      Map<String, String>[] maps) {
    @NonNull Object[] o1 = nonNullStrings;
    @Nullable Object[] o2 = nullableStrings;
    // :: error: (assignment)
    @Nullable Object[] o3 = nonNullStrings;
    // :: error: (assignment)
    @NonNull Object[] o4 = nullableStrings;
    @NonNull Object[] o5 = maps;
  }

  static <N extends @NonNull Object, M extends @Nullable Object> void typeVariables(
      N[] nArr, M[] mArr, @Nullable N[] nullableNArr, N[][] nArr2, M[][] mArr2) {
    @NonNull Object[] o1 = nArr;
    // :: error: (assignment)
    @Nullable Object[] o2 = nArr;
    // M can be instantiated as either @NonNull or @Nullable, so neither assignment is safe.
    // :: error: (assignment)
    @NonNull Object[] o3 = mArr;
    // :: error: (assignment)
    @Nullable Object[] o4 = mArr;
    @Nullable Object[] o5 = nullableNArr;
    @NonNull Object[][] o6 = nArr2;
    // :: error: (assignment)
    @Nullable Object[][] o7 = mArr2;
  }

  static void typeArguments(
      List<@NonNull String>[] nonNullLists,
      ArrayList<@NonNull String>[] nonNullArrayLists,
      ArrayList<@Nullable String>[] nullableArrayLists) {
    List<@NonNull String>[] l1 = nonNullArrayLists;
    List<@Nullable String>[] l2 = nullableArrayLists;
    // :: error: (assignment)
    List<@Nullable String>[] l3 = nonNullArrayLists;
    // :: error: (assignment)
    List<@NonNull String>[] l4 = nullableArrayLists;
    // Writing a List<@Nullable String> into l5 would put it in nonNullArrayLists.
    // :: error: (assignment)
    List<? extends @Nullable String>[] l5 = nonNullArrayLists;
    // :: error: (assignment)
    List<? extends @Nullable String>[] l6 = nonNullLists;
  }

  static void twoDimensional(@NonNull Object[][] arrs) {
    // Writing a `@Nullable Object[]` into o would put it in arrs.
    // :: error: (assignment)
    @NonNull Object[] o = arrs;
  }

  static void writeThrough(@NonNull Object[][] arrs) {
    // :: error: (argument)
    storeNullableArray(arrs);
    arrs[0][0].toString();
  }

  static void storeNullableArray(@NonNull Object[] a) {
    a[0] = new @Nullable Object[] {null};
  }

  static void twoDimensionalDifferentJavaType(
      @NonNull Integer[][] nonNullInts, @Nullable Integer[][] nullableInts) {
    @NonNull Object[][] o1 = nonNullInts;
    @Nullable Object[][] o2 = nullableInts;
    // :: error: (assignment)
    @Nullable Object[][] o3 = nonNullInts;
    // :: error: (assignment)
    @NonNull Object[][] o4 = nullableInts;
    @NonNull Object[][][] o5 = new @NonNull Integer[0][][];
  }

  static <T extends @NonNull Object> void take(T[] a, T[] b) {}

  static <U extends @NonNull Object> void inference(U[] uArr, @NonNull Object[] oArr) {
    take(uArr, oArr);
  }
}
