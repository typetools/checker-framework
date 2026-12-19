class Outer {
  class Inner {
    Inner(int i) {}
  }
}

// The CFG of the constructor tests `outer` for null before it evaluates `mark()`.  CFGProcessor
// uses the last constructor that it finds, so this class comes last in this file.
public class QualifiedSuperCall extends Outer.Inner {
  QualifiedSuperCall(Outer outer) {
    outer.super(mark());
  }

  static int mark() {
    return 0;
  }
}
