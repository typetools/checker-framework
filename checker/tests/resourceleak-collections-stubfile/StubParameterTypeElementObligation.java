// A stub file can give the elements of a method's parameter an obligation that the method's
// declaration in bytecode does not express.  The parameter is then a resource collection, which
// by default is @NotOwningCollection, so it accepts a resource collection as an argument.

import java.util.List;
import java.util.Locale;
import java.util.Properties;

class StubParameterTypeElementObligation {

  void pass(Properties properties, List<Locale.LanguageRange> ranges) {
    // :: error: unfulfilled.collection.obligations
    Locale.lookupTag(ranges, properties.stringPropertyNames());
  }
}
