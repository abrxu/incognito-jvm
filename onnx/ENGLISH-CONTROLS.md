# English public references

The built-in rules and English model can mistake a product code for an SSN.
They keep some hyphenated codes visible in explicit inventory fields and
replacement instructions. A label must start the record or follow a field
separator, so a phrase such as `Reference for this SKU` does not qualify.

The inventory exception never removes a 3-3-4 phone number, even in a field
such as `Warehouse SKU: 415-555-0135.` For other formats like
`Warehouse SKU: 15-4928375.`, the model can split a code at the hyphens.
Only phone and identifier predictions inside a qualifying code can be removed.
Predictions crossing its boundary retain protection.

The exception skips bare numbers and ambiguous labels like `Lot`. A recognized
contact, SSN or tax identifier cue anywhere in the message preserves protection
for every matching code, even across line breaks. This can also mask unrelated
stock numbers. Custom detectors can still protect a product code.

The English model also discounts some address predictions at the start of
organization notices, complete energy readings with units and batch numbers
following a routing or shipping code description. Strict can still mask long
digit strings. These are contextual decisions. A personal identifier printed
under the wrong field can be exposed. Check mixed records before sending them.

See [profile tests](../core/src/test/java/incognito/DetectionProfileTests.java)
and [English model tests](src/test/java/incognito/onnx/EnglishDetectorTests.java).
