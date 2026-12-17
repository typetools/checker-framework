// A reference cast does not change which object a receiver, an argument, or an assignment target
// denotes.

import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class CastAtCallSiteSeonly {

  static class Cell {
    int val;

    @SideEffectFree
    Cell() {}

    @SideEffectsOnly("this")
    void bump() {
      val++;
    }
  }

  Object held = new Cell();

  @SideEffectsOnly("#1")
  static void touch(Cell c) {
    c.val++;
  }

  @SideEffectsOnly("this")
  void castOfPermittedField() {
    touch((Cell) this.held);
    ((Cell) this.held).bump();
    ((Cell) held).val = 1;
  }

  @SideEffectsOnly("this")
  void castOfParameter(Object p) {
    // :: error: (purity.incorrect.sideeffectsonly)
    touch((Cell) p);
    // :: error: (purity.incorrect.sideeffectsonly)
    ((Cell) p).bump();
    // :: error: (purity.incorrect.sideeffectsonly)
    ((Cell) p).val = 1;
  }
}
