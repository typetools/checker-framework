package packageprivatebox.sub;

import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;
import packageprivatebox.base.ConcretePackagePrivateBoxBase;

// `ConcreteSubBox.box()` overrides `HasBox.box()`, but it does not override the package-private
// `ConcretePackagePrivateBoxBase.box()`, which is in another package.
public class ConcreteSubBox extends ConcretePackagePrivateBoxBase implements HasBox {

  Narrow subBox = new Narrow();

  @Override
  @Pure
  public Narrow box() {
    return subBox;
  }

  // On a `ConcreteSubBox`, a call of `HasBox.box()` runs `ConcreteSubBox.box()`, so the overridden
  // method's annotation and this one denote the same object.
  @Override
  @SideEffectsOnly("this.box()")
  public void clearBox() {
    box().content = null;
  }

  @Override
  @SideEffectsOnly("this.box().inner()")
  public void clearInner() {
    box().inner().content = null;
  }

  // The inherited annotation permits modifying the result of `inner()` on the `Wide` that
  // `ConcretePackagePrivateBoxBase.box()` returns, which is what `clearBaseInner2()` modifies.
  @Override
  public void clearBaseInner() {
    clearBaseInner2();
  }

  // `clearBaseBox()` modifies the result of `ConcretePackagePrivateBoxBase.box()`, not the result
  // of `ConcreteSubBox.box()`.
  @SideEffectsOnly("this.box()")
  void callsClearBaseBox() {
    // :: error: (purity.incorrect.sideeffectsonly)
    clearBaseBox();
  }
}
