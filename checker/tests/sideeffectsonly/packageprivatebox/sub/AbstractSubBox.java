package packageprivatebox.sub;

import org.checkerframework.dataflow.qual.SideEffectsOnly;
import packageprivatebox.base.PackagePrivateBoxBase;

// `AbstractSubBox` inherits the abstract method `HasBox.box()`.  It does not inherit the abstract
// method `PackagePrivateBoxBase.box()`, which is package-private in another package.  So,
// `this.box()` in the annotation of `HasBox.clearBox()` and `this.box()` in the annotation of
// `PackagePrivateBoxBase.clearBaseBox()` might run different methods.
public abstract class AbstractSubBox extends PackagePrivateBoxBase implements HasBox {

  @SideEffectsOnly("this.box()")
  void callsClearBox() {
    clearBox();
  }

  @SideEffectsOnly("this.box()")
  void callsClearBaseBox() {
    // :: error: (purity.incorrect.sideeffectsonly)
    clearBaseBox();
  }
}
