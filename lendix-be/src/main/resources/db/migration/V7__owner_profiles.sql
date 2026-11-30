INSERT INTO customers(full_name,dni,phone,email,notes)
SELECT 'Victor Torreblanca', LPAD((10000000 + (ABS(hashtext('victor-torreblanca')) % 89999999))::text, 8, '0'), '9' || LPAD((10000000 + (ABS(hashtext('victor-phone')) % 89999999))::text, 8, '0'), NULL, 'Propietario de Lendix'
WHERE NOT EXISTS (SELECT 1 FROM customers WHERE lower(full_name) = 'victor torreblanca');

INSERT INTO customers(full_name,dni,phone,email,notes)
SELECT 'Marcos Torreblanca', LPAD((10000000 + (ABS(hashtext('marcos-torreblanca')) % 89999999))::text, 8, '0'), '9' || LPAD((10000000 + (ABS(hashtext('marcos-phone')) % 89999999))::text, 8, '0'), NULL, 'Propietario de Lendix'
WHERE NOT EXISTS (SELECT 1 FROM customers WHERE lower(full_name) = 'marcos torreblanca');
