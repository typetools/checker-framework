// The defaults are written here, so that the classes in this package write no path shape
// qualifier.
@DefaultQualifier(
    value = HasName.class,
    locations = {TypeUseLocation.RETURN, TypeUseLocation.FIELD, TypeUseLocation.LOCAL_VARIABLE})
package pathshapedefaults;

import org.checkerframework.checker.nullness.qual.HasName;
import org.checkerframework.framework.qual.DefaultQualifier;
import org.checkerframework.framework.qual.TypeUseLocation;
