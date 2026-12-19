// A stub file can give the elements of a method's result an obligation that the method's
// declaration in bytecode does not express.  The result is then a resource collection.

import java.util.Properties;

class StubReturnTypeElementObligation {

  void discard(Properties properties) {
    // :: error: unfulfilled.collection.obligations
    properties.stringPropertyNames();
  }
}
