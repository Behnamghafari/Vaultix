# Room schema exports

Generated Room schema JSON files belong in this directory and must be committed
with every database schema version change.

Expected layout:

```
app/schemas/
  ir.behnamghafari.vaultix.data.VaultixDatabase/
    1.json
```

Do not hand-edit generated JSON. The `:app:verifyRoomSchemaExport` Gradle task
checks that the configured Room compiler exports the current version and includes
both operation journal tables.
