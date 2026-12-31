import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

// It is an error to write both @SideEffectsOnly and @SideEffectFree on a method, but it is not an
// error to write @SideEffectsOnly on a method that inherits @SideEffectFree.  This test is for a
// checker with subcheckers, because each checker stores inherited annotations in the method's
// element, where a later checker must not mistake them for written ones.
public class InheritedPurityAnnotationConflict {

  static int ticks;

  static class Super {
    @SideEffectFree
    void m() {}
  }

  static class InheritsSideEffectFree extends Super {
    @Override
    @SideEffectsOnly("InheritedPurityAnnotationConflict.ticks")
    void m() {}
  }

  static class InheritsFromObject {
    @Override
    @SideEffectsOnly("InheritedPurityAnnotationConflict.ticks")
    public String toString() {
      // :: error: (purity.assign.field)
      ticks++;
      return "";
    }
  }

  static class WritesBoth extends Super {
    @Override
    @SideEffectsOnly("InheritedPurityAnnotationConflict.ticks")
    @SideEffectFree
    // :: error: (purity.annotation.conflict)
    void m() {}
  }
}
