// An array that a call site creates might also be held by a local variable, if the array is the
// value
// of an assignment expression.  A store through the local variable changes the array.

import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class AssignmentInArgumentSeonly {

  static class Cell {
    int val;
  }

  @SideEffectsOnly("#1[0]")
  static void bumpFirst(Cell[][]... grids) {
    grids[0][0][0].val++;
  }

  @SideEffectsOnly("#1")
  static void bumpGrid(Cell[][] grid) {
    grid[0][0].val++;
  }

  static class Holder {
    @SideEffectsOnly("#1[0]")
    Holder(Cell[][]... grids) {
      grids[0][0][0].val++;
    }
  }

  // The second argument stores `other` in an array that the first argument holds.
  @SideEffectsOnly("#1")
  static void storedByLaterArgument(Cell permitted, Cell other) {
    Cell[] row;
    // :: error: (purity.incorrect.sideeffectsonly)
    bumpFirst(new Cell[][] {row = new Cell[1]}, new Cell[][] {new Cell[] {row[0] = other}});
  }

  @SideEffectsOnly("#1")
  static void storedByLaterConstructorArgument(Cell permitted, Cell other) {
    Cell[] row;
    // :: error: (purity.incorrect.sideeffectsonly)
    new Holder(new Cell[][] {row = new Cell[1]}, new Cell[][] {new Cell[] {row[0] = other}});
  }

  @SideEffectsOnly("#1")
  static void storedByLaterStatement(Cell permitted, Cell other) {
    Cell[] row;
    Cell[][] grid = {row = new Cell[1]};
    row[0] = other;
    // :: error: (purity.incorrect.sideeffectsonly)
    bumpGrid(grid);
  }

  @SideEffectsOnly("#1")
  static void storesPermittedValue(Cell permitted, Cell other) {
    Cell[] row;
    bumpFirst(new Cell[][] {row = new Cell[1]}, new Cell[][] {new Cell[] {row[0] = permitted}});
    new Holder(new Cell[][] {row = new Cell[1]}, new Cell[][] {new Cell[] {row[0] = permitted}});
  }

  // The second argument holds `other`, but the callee modifies only the first argument.
  @SideEffectsOnly("#1")
  static void storesNothingInFirstArgument(Cell permitted, Cell other) {
    Cell[] row;
    bumpFirst(new Cell[][] {row = new Cell[1]}, new Cell[][] {new Cell[] {other}});
    new Holder(new Cell[][] {row = new Cell[1]}, new Cell[][] {new Cell[] {other}});
  }
}
