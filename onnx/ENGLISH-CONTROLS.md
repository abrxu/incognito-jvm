# English public references

The built-in rules and English model can mistake a product code for an SSN
or phone number. They keep some hyphenated codes visible in explicit inventory
fields such as `Warehouse SKU: 415-555-0135.` and replacement instructions.
The model can split a code at the hyphens. Only phone and identifier predictions
inside the code qualify. Predictions crossing the boundary retain protection.

The exception skips bare numbers and ambiguous labels like `Lot`. A contact,
SSN or tax identifier cue anywhere in the message preserves protection for every
matching code, even across line breaks. This can also mask unrelated stock
numbers. Custom detectors can still protect a product code.

The English model also discounts some address predictions at the start of
organization notices, complete energy readings with units and batch numbers
following a routing or shipping code description. Strict can still mask long
digit strings. These are contextual decisions. A personal identifier printed
under the wrong field can be exposed. Check mixed records before sending them.

See [profile tests](../core/src/test/java/incognito/DetectionProfileTests.java)
and [English model tests](src/test/java/incognito/onnx/EnglishDetectorTests.java).
