# Query builders

```{contents}
:depth: 3
```

The package `org.seasar.doma.jdbc.builder` provides SQL builders.

When it is difficult to build a SQL statement with [Queries](../query/index.md) or [Unified Criteria API](../query-dsl.md),
consider to use the SQL builders in [Default method](#dao-default-method).

:::{warning}
The SQL builders parse the strings passed to the `sql` method as an [SQL template](../sql.md).
Never pass untrusted values, such as values taken from an HTTP request, to the `sql` method.
Such values can change the SQL statement and add SQL template directives.
Pass values with the `param` or `params` method instead.
:::

## Search

```java
void doSomething() {
    SelectBuilder builder = SelectBuilder.newInstance(config);
    builder.sql("select");
    builder.sql("id").sql(",");
    builder.sql("name").sql(",");
    builder.sql("salary");
    builder.sql("from Emp");
    builder.sql("where");
    builder.sql("job_type = ").literal(String.class, "fulltime");
    builder.sql("and");
    builder.sql("name like ").param(String.class, "S%");
    builder.sql("and");
    builder.sql("age in (").params(Integer.class, Arrays.asList(20, 30, 40)).sql(")");
    List<Emp> employees = builder.getEntityResultList(Emp.class);
}
```

You can get result of the SQL execution in various ways.

### Single record search

- getScalarSingleResult
- getOptionalScalarSingleResult
- getEntitySingleResult
- getOptionalEntitySingleResult
- getMapSingleResult
- getOptionalMapSingleResult

### Multiple records search

- getScalarResultList
- getOptionalScalarResultList
- getEntityResultList
- getMapResultList

### Stream search

- streamAsScalar
- streamAsOptionalScalar
- streamAsEntity
- streamAsMap

## Insert

```java
void doSomething() {
    InsertBuilder builder = InsertBuilder.newInstance(config);
    builder.sql("insert into Emp");
    builder.sql("(name, salary)");
    builder.sql("values (");
    builder.param(String.class, "SMITH").sql(", ");
    builder.param(BigDecimal.class, new BigDecimal(1000)).sql(")");
    builder.execute();
}
```

## Insert from a map

`MapInsertBuilder` builds an INSERT statement from a map whose keys are column names:

```java
void doSomething() {
    MapInsertBuilder builder = MapInsertBuilder.newInstance(config, "Emp");
    Map<String, Object> employee = new LinkedHashMap<>();
    employee.put("name", "SMITH");
    employee.put("salary", new BigDecimal(1000));
    builder.execute(employee);
}
```

`MapBatchInsertBuilder` executes INSERT statements in a batch.
All maps must have the same keys:

```java
void doSomething(List<Map<String, Object>> employees) {
    MapBatchInsertBuilder builder = MapBatchInsertBuilder.newInstance(config, "Emp");
    builder.batchSize(10);
    builder.execute(employees);
}
```

:::{warning}
These builders embed the table name and the map keys in the SQL as they are, without quotation or escaping.
Never use untrusted values, such as the keys of a map built from an HTTP request, as the table name or the map keys.
Check them against a list of the names that your application allows.

These builders reject a table name or a map key that contains any of the following characters or sequences:

- Single quotation mark `'`
- Semicolon `;`
- Double hyphen `--`
- Slash followed by an asterisk `/*`

This check keeps the names from adding SQL template directives,
but it does not reject syntax specific to each database, such as the MySQL comment character `#`.
:::

## Update

```java
void doSomething() {
    UpdateBuilder builder = UpdateBuilder.newInstance(config);
    builder.sql("update Emp");
    builder.sql("set");
    builder.sql("name = ").param(String.class, "SMIHT").sql(",");
    builder.sql("salary = ").param(BigDecimal.class, new BigDecimal("1000"));
    builder.sql("where");
    builder.sql("id = ").param(int.class, 10);
    builder.execute();
}
```

## Delete

```java
void doSomething() {
    DeleteBuilder builder = DeleteBuilder.newInstance(config);
    builder.sql("delete from Emp");
    builder.sql("where");
    builder.sql("name = ").param(String.class, "SMITH");
    builder.sql("and");
    builder.sql("salary = ").param(BigDecimal.class, new BigDecimal(1000));
    builder.execute();
}
```
