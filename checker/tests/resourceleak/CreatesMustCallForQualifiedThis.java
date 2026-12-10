// The checker compares a qualified "this" or "super" receiver of an owning-field assignment, such
// as "Outer.this" or "Outer.super", to a @CreatesMustCallFor target by the class of the object
// that each one denotes.

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import org.checkerframework.checker.calledmethods.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

@InheritableMustCall("close")
class CreatesMustCallForQualifiedThis {
  protected @Owning InputStream is;

  @EnsuresCalledMethods(value = "this.is", methods = "close")
  public void close() throws IOException {
    is.close();
  }

  CreatesMustCallForQualifiedThis() throws IOException {
    if (CreatesMustCallForQualifiedThis.this.is == null) {
      CreatesMustCallForQualifiedThis.this.is = new FileInputStream("foo.txt");
    }
  }

  @CreatesMustCallFor("this")
  void reassignThroughOwnQualifiedThis() throws IOException {
    if (CreatesMustCallForQualifiedThis.this.is == null) {
      CreatesMustCallForQualifiedThis.this.is = new FileInputStream("foo.txt");
    }
  }

  // :: error: [missing.creates.mustcall.for]
  void reassignThroughOwnQualifiedThisWithoutCreatesMustCallFor() throws IOException {
    if (CreatesMustCallForQualifiedThis.this.is == null) {
      CreatesMustCallForQualifiedThis.this.is = new FileInputStream("foo.txt");
    }
  }

  @InheritableMustCall("close")
  class Inner {
    public void close() {}

    // :: error: [missing.creates.mustcall.for]
    Inner() throws IOException {
      if (is == null) {
        is = new FileInputStream("foo.txt");
      }
    }

    // :: error: [missing.creates.mustcall.for]
    Inner(int i) throws IOException {
      if (CreatesMustCallForQualifiedThis.this.is == null) {
        CreatesMustCallForQualifiedThis.this.is = new FileInputStream("foo.txt");
      }
    }

    @CreatesMustCallFor("CreatesMustCallForQualifiedThis.this")
    void reassignOuterImplicitly() throws IOException {
      if (is == null) {
        is = new FileInputStream("foo.txt");
      }
    }

    @CreatesMustCallFor("this")
    // :: error: [incompatible.creates.mustcall.for]
    void reassignOuterImplicitlyWithWrongTarget() throws IOException {
      if (is == null) {
        is = new FileInputStream("foo.txt");
      }
    }

    @CreatesMustCallFor("this")
    // :: error: [incompatible.creates.mustcall.for]
    void reassignOuterWithWrongTarget() throws IOException {
      if (CreatesMustCallForQualifiedThis.this.is == null) {
        CreatesMustCallForQualifiedThis.this.is = new FileInputStream("foo.txt");
      }
    }
  }
}
