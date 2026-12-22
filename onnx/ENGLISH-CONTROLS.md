# English public references

The built-in rules and English model can mistake a product code for an SSN.
They keep some hyphenated codes visible in explicit inventory fields and
replacement instructions. A product label normally starts the record or
follows a field separator. In prose, a physical object can qualify an adjacent
label. Explicit catalog references and phrases such as `with asset tag` also qualify.
Examples include *the drill marked 000-47-2385* and *the motor bearing the stamp
000-47-2385*. Generic markings must follow the object directly. Other cues include
packaging quantities such as *boxes of product*, a stock field followed by a
dash and description, or an asset field followed by a maintenance status.
Catalog entries can qualify when explicitly listed under a part or stock
code, or when a part field precedes a quantity column. The detector also
recognizes serial numbers after a short location phrase, as in *the motor
in the shed bears serial number 000-47-2385*, and readings from an asset tag
attached to a physical object.

A bare serial number or `Reference for this SKU` does not qualify. For ungrouped
equipment numbers, the exception applies only to a complete model prediction
of type `DOCUMENT` with six to nine digits.

The inventory exception never removes a 3-3-4 phone number, even in a field
such as `Warehouse SKU: 415-555-0135.` For other formats like
`Warehouse SKU: 15-4928375.`, the model can split a code at the hyphens.
Only phone and identifier predictions inside a qualifying code can be removed.
Predictions crossing its boundary retain protection.

The exception skips bare numbers and ambiguous labels like `Lot`. A recognized
contact, personal identifier or financial cue anywhere in the message preserves protection
for every matching code, even across line breaks. Examples include
*student ID*, *SSA number*, *E.I.N.* and *Mara’s number*. A separate ID
reference can also refer back to the code. The exception still permits
equipment labels such as *motor part ID*. These safeguards can mask unrelated
stock numbers. Custom detectors can still protect a product code.

The English model also discounts some address predictions at the start of
organization notices, complete energy readings with units and batch numbers
following a routing or shipping code description. Strict can still mask long
digit strings. These are contextual decisions. A personal identifier printed
under the wrong field can be exposed. Check mixed records before sending them.

See [profile tests](../core/src/test/java/incognito/DetectionProfileTests.java)
and [English model tests](src/test/java/incognito/onnx/EnglishDetectorTests.java).
