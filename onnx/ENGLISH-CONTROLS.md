# English public references

The built-in profile rules and the English model can both mark a replacement part
as an SSN. Both keep a complete hyphenated code visible in a stock or catalog field
or a replacement instruction. A bare number and an ambiguous phrase such as
`Part 000-02-9875 is my SSN.` retain protection. An SSN or tax identifier cue anywhere in the message
preserves protection for every matching code, even across line breaks. This can
also mask unrelated stock numbers. Custom detectors can still protect a product code.

The English model also discounts some address predictions at the start of
organization notices, complete energy readings with units and batch numbers
following a routing or shipping code description. Strict can still mask long
digit strings. These are contextual decisions. A personal identifier printed
under the wrong field can be exposed. Check mixed records before sending them.

See [profile tests](../core/src/test/java/incognito/DetectionProfileTests.java)
and [English model tests](src/test/java/incognito/onnx/EnglishDetectorTests.java).
