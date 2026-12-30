import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;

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

  void elementOfNewlyAllocatedRow() {
    // :: error: [new.array]
    (new @Nullable Object[1][1])[0][0] = "";
    // :: error: [new.array] :: error: (dereference.of.nullable)
    (new @Nullable Object[1][1])[0][0].toString();
  }

  // A fresh outer array whose initializer is an existing row denotes that row at each evaluation.
  void elementOfExistingRow(@Nullable Object[] row) {
    (new @Nullable Object[][] {row})[0][0] = "";
    (new @Nullable Object[][] {row})[0][0].toString();
  }

  // The constant index selects the existing row, not the fresh one.
  void elementOfExistingRowBesideFreshRow(@Nullable Object[] row) {
    (new @Nullable Object[][] {row, new @Nullable Object[1]})[0][0] = "";
    (new @Nullable Object[][] {row, new @Nullable Object[1]})[0][0].toString();
  }

  // The constant index selects the fresh row.
  void elementOfFreshRowBesideExistingRow(@Nullable Object[] row) {
    (new @Nullable Object[][] {row, new @Nullable Object[1]})[1][0] = "";
    // :: error: (dereference.of.nullable)
    (new @Nullable Object[][] {row, new @Nullable Object[1]})[1][0].toString();
  }

  // The index might select the fresh row.
  void elementOfRowAtUnknownIndexBesideFreshRow(@Nullable Object[] row, int i) {
    (new @Nullable Object[][] {row, new @Nullable Object[1]})[i][0] = "";
    // :: error: (dereference.of.nullable)
    (new @Nullable Object[][] {row, new @Nullable Object[1]})[i][0].toString();
  }

  // The fresh array supplies only the index, so the assignment writes the element `matrix[0][0]`.
  void elementOfExistingArrayWithFreshArrayInIndex(@Nullable Object[][] matrix) {
    matrix[(new int[0]).length][0] = "";
    matrix[(new int[0]).length][0].toString();
  }

  // The length of a fresh array depends only on the number of its initializers, not on their
  // identity, so the index is always 1.
  void elementOfExistingArrayWithInitializedFreshArrayInIndex(@Nullable Object[] a) {
    a[(new Object[] {new Object[0]}).length] = "";
    a[(new Object[] {new Object[0]}).length].toString();
  }

  // A side-effect-free call that is not deterministic might return a different row at each call
  // (see `freshRow` below).
  void elementOfRowFromNondeterministicCall() {
    freshRow()[0] = "";
    // :: error: (dereference.of.nullable)
    freshRow()[0].toString();
  }

  // Might return a different value for each fresh array that it is passed.
  @Pure
  static int pick(int[] key) {
    return System.identityHashCode(key) & 1;
  }

  // The index depends on the identity of a fresh array, so it might select a different row at each
  // evaluation.
  void elementOfRowSelectedByFreshArrayIdentity(@Nullable Object[][] matrix) {
    matrix[pick(new int[1])][0] = "";
    // :: error: (dereference.of.nullable)
    matrix[pick(new int[1])][0].toString();
  }

  // The index depends on the identity of a fresh array, so it might select a different element at
  // each evaluation.
  void elementSelectedByFreshArrayIdentity(@Nullable Object[] a) {
    a[pick(new int[1])] = "";
    // :: error: (dereference.of.nullable)
    a[pick(new int[1])].toString();
  }

  static class Holder {
    @Nullable Object[] row = new @Nullable Object[1];
  }

  // After `h.row` is reassigned, the initializer denotes a different row.
  void elementOfReassignedExistingRow(Holder h) {
    (new @Nullable Object[][] {h.row})[0][0] = "";
    h.row = new @Nullable Object[1];
    // :: error: (dereference.of.nullable)
    (new @Nullable Object[][] {h.row})[0][0].toString();
  }

  // After `rows[0]` is reassigned, the initializer denotes a different row.
  void elementOfReassignedExistingElementRow(
      @Nullable Object[][] rows, @Nullable Object[] replacement) {
    (new @Nullable Object[][] {rows[0]})[0][0] = "";
    rows[0] = replacement;
    // :: error: (dereference.of.nullable)
    (new @Nullable Object[][] {rows[0]})[0][0].toString();
  }

  // An unchanged existing row keeps the element's value.
  void elementOfUnchangedExistingElementRow(@Nullable Object[][] rows) {
    (new @Nullable Object[][] {rows[0]})[0][0] = "";
    (new @Nullable Object[][] {rows[0]})[0][0].toString();
  }

  @SideEffectFree
  static @Nullable Object[] freshRow() {
    return new @Nullable Object[1];
  }

  // A side-effect-free call might return a different row at each evaluation.
  void elementOfRowFromSideEffectFreeCall() {
    (new @Nullable Object[][] {freshRow()})[0][0] = "";
    // :: error: (dereference.of.nullable)
    (new @Nullable Object[][] {freshRow()})[0][0].toString();
  }
}
