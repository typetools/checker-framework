// Test case for assigning an owning field through "super" in a constructor.  As for "this", the
// assignment transfers ownership only on normal return:  if the constructor throws an exception,
// then the object under construction is inaccessible, and the resource is leaked.
//
// Each constructor that throws does so in the branch that assigns the field, not after the two
// branches join.  At a join, the checker merges the called-methods facts of the branches, so it
// would forget that the other branch closed `tmp` and would report a leak whether or not the
// assignment transfers ownership.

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
        throw new IOException();
      } else {
        tmp.close();
      }
    }

    Sub(int i) throws IOException {
      // :: error: [required.method.not.called]
      InputStream tmp = new FileInputStream("foo.txt");
      if (super.is == null) {
        super.is = tmp;
        throw new IOException();
      } else {
        tmp.close();
      }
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
        throw new IOException();
      } else {
        tmp.close();
      }
    }

    Sub(short s) throws IOException {
      // :: error: [required.method.not.called]
      InputStream tmp = new FileInputStream("foo.txt");
      if (Sub.this.is == null) {
        Sub.this.is = tmp;
        throw new IOException();
      } else {
        tmp.close();
      }
    }

    Sub(float f) throws IOException {
      InputStream tmp = new FileInputStream("foo.txt");
      if (Sub.super.is == null) {
        Sub.super.is = tmp;
      } else {
        tmp.close();
      }
    }

    // The initializer of the anonymous class runs while this constructor constructs the Sub
    // object, so if the initializer throws an exception, then the Sub object is inaccessible.
    Sub(double d) throws IOException {
      new Object() {
        {
          // :: error: [required.method.not.called]
          InputStream tmp = new FileInputStream("foo.txt");
          if (Sub.this.is == null) {
            Sub.this.is = tmp;
            throw new IOException();
          } else {
            tmp.close();
          }
        }
      };
    }

    Sub(byte b) throws IOException {
      new Object() {
        {
          InputStream tmp = new FileInputStream("foo.txt");
          if (Sub.this.is == null) {
            Sub.this.is = tmp;
          } else {
            tmp.close();
          }
        }
      };
    }

    class Inner {
      // The field belongs to the enclosing Sub object, which remains accessible if this
      // constructor throws an exception, so the assignment transfers ownership on all exits.
      // :: error: [missing.creates.mustcall.for]
      Inner() throws IOException {
        InputStream tmp = new FileInputStream("foo.txt");
        if (Sub.super.is == null) {
          Sub.super.is = tmp;
          throw new IOException();
        } else {
          tmp.close();
        }
      }
    }
  }
}
