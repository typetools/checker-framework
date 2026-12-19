// A top-level class that extends an inner class inherits the annotations of the inner class's
// methods.  An inherited annotation that names the inner class's enclosing instance does not name
// `this`: it names the enclosing instance of the inner-class part of the receiver, which code in
// the subclass cannot name.

import org.checkerframework.dataflow.qual.SideEffectsOnly;

class TopLevelSubclassOfInnerSeonlyOuter {
  int n;

  class Parent {
    int count;

    @SideEffectsOnly("TopLevelSubclassOfInnerSeonlyOuter.this")
    void bumpOuter() {
      n++;
    }
  }
}

public class TopLevelSubclassOfInnerSeonly extends TopLevelSubclassOfInnerSeonlyOuter.Parent {
  TopLevelSubclassOfInnerSeonly(TopLevelSubclassOfInnerSeonlyOuter outer) {
    outer.super();
  }

  // The inherited annotation does not permit modifying `this`.
  @Override
  void bumpOuter() {
    // :: error: (purity.incorrect.sideeffectsonly)
    this.count++;
  }
}
