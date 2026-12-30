import org.checkerframework.checker.nullness.qual.Nullable;

// Each evaluation of an array creation expression creates a different array, so an assignment to an
// element of one fresh array says nothing about the element of another fresh array.
public class FreshArrayElementAssignment {

  void elementOfFreshArray() {
    (new @Nullable Object[1])[0] = "";
    // :: error: (dereference.of.nullable)
    (new @Nullable Object[1])[0].toString();
  }

  void elementOfElementOfFreshArray() {
    (new @Nullable Object[][] {new @Nullable Object[1]})[0][0] = "";
    // :: error: (dereference.of.nullable)
    (new @Nullable Object[][] {new @Nullable Object[1]})[0][0].toString();
  }

  // Each fresh array holds the same existing array.
  void elementOfExistingArrayInFreshArray(@Nullable Object[] existing) {
    (new @Nullable Object[][] {existing})[0][0] = "";
    (new @Nullable Object[][] {existing})[0][0].toString();
  }

  void reassignedElementOfExistingArrayInFreshArray(@Nullable Object[] existing) {
    (new @Nullable Object[][] {existing})[0][0] = "";
    existing[0] = null;
    // :: error: (dereference.of.nullable)
    (new @Nullable Object[][] {existing})[0][0].toString();
  }

  @Nullable String[] field = new @Nullable String[1];

  int unrelatedField;

  // The type of the field is unrelated to that of the fresh array that contains its value.
  void elementOfReassignedFieldInFreshArray() {
    (new @Nullable String[][] {field})[0][0] = "";
    field = new @Nullable String[1];
    // :: error: (dereference.of.nullable)
    (new @Nullable String[][] {field})[0][0].toString();
  }

  void elementOfFieldInFreshArray() {
    (new @Nullable String[][] {field})[0][0] = "";
    unrelatedField = 1;
    (new @Nullable String[][] {field})[0][0].toString();
  }
}
