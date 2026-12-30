package packageprivatebox.base;

import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

// A class whose package-private `box()` is not inherited by a subclass in another package; see
// `packageprivatebox.sub.AbstractSubBox`.
public abstract class PackagePrivateBoxBase {

  public static class Wide {
    public Object content;

    @Pure
    public Wide inner() {
      return this;
    }
  }

  public static class Narrow extends Wide {
    @Override
    @Pure
    public Wide inner() {
      return this;
    }
  }

  @Pure
  abstract Wide box();

  @SideEffectsOnly("this.box()")
  public void clearBaseBox() {
    box().content = null;
  }

  @SideEffectsOnly("this.box().inner()")
  public void clearBaseInner() {
    box().inner().content = null;
  }

  @SideEffectsOnly("this.box().inner()")
  public void clearBaseInner2() {
    box().inner().content = null;
  }
}
