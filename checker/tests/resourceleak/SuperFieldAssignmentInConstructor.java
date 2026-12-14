// Test case for assigning an owning field through "super" in a constructor.  As for "this", the
// assignment transfers ownership only on normal return:  if the constructor throws an exception,
// then the object under construction is inaccessible, and the resource is leaked.

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import org.checkerframework.checker.calledmethods.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

class SuperFieldAssignmentInConstructor {

  @InheritableMustCall("close")
  static class Base {
    protected @Owning InputStream is;

    @EnsuresCalledMethods(value = "this.is", methods = "close")
    public void close() throws IOException {
      is.close();
    }
  }

  static class Sub extends Base {
    Sub(boolean b) throws IOException {
      // :: error: [required.method.not.called]
      InputStream tmp = new FileInputStream("foo.txt");
      if (this.is == null) {
        this.is = tmp;
      } else {
        tmp.close();
      }
      throw new IOException();
    }

    Sub(int i) throws IOException {
      // :: error: [required.method.not.called]
      InputStream tmp = new FileInputStream("foo.txt");
      if (super.is == null) {
        super.is = tmp;
      } else {
        tmp.close();
      }
      throw new IOException();
    }

    Sub(long l) throws IOException {
      InputStream tmp = new FileInputStream("foo.txt");
      if (super.is == null) {
        super.is = tmp;
      } else {
        tmp.close();
      }
    }

    Sub(char c) throws IOException {
      // :: error: [required.method.not.called]
      InputStream tmp = new FileInputStream("foo.txt");
      if (Sub.super.is == null) {
        Sub.super.is = tmp;
      } else {
        tmp.close();
      }
      throw new IOException();
    }

    Sub(short s) throws IOException {
      // :: error: [required.method.not.called]
      InputStream tmp = new FileInputStream("foo.txt");
      if (Sub.this.is == null) {
        Sub.this.is = tmp;
      } else {
        tmp.close();
      }
      throw new IOException();
    }

    Sub(float f) throws IOException {
      InputStream tmp = new FileInputStream("foo.txt");
      if (Sub.super.is == null) {
        Sub.super.is = tmp;
      } else {
        tmp.close();
      }
    }

    class Inner {
      // The field belongs to the enclosing Sub object, which remains accessible if this
      // constructor throws an exception, so the assignment transfers ownership on all exits.
      // :: error: [missing.creates.mustcall.for]
      Inner() throws IOException {
        InputStream tmp = new FileInputStream("foo.txt");
        if (Sub.super.is == null) {
          Sub.super.is = tmp;
        } else {
          tmp.close();
        }
        throw new IOException();
      }
    }
  }
}
