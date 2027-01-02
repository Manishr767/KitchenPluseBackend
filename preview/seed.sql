-- Only included in the temporary isolated demo Docker image.
INSERT INTO branch(code,name,address) VALUES ('MAIN','Main Street','Fictional sample branch'),('RIVER','Riverside','Fictional sample branch'),('CITY','City Centre','Fictional sample branch');
INSERT INTO ingredient(name,stock_unit_id)
SELECT v.name,u.id FROM (VALUES ('Rice','kg'),('Tofu','kg'),('Cooking oil','l'),('Garlic','kg')) v(name,symbol) JOIN unit u ON u.symbol=v.symbol;
INSERT INTO users(branch_id,name,email,password_hash,role,is_active)
SELECT id,'Demo stock recorder '||code, lower(code)||'-recorder@example.test','disabled-fixture','BRANCH_STAFF',false FROM branch;
INSERT INTO users(name,email,password_hash,role,is_active) VALUES ('Demo warehouse recorder','warehouse-recorder@example.test','disabled-fixture','WAREHOUSE_MANAGER',false),('Demo office recorder','office-recorder@example.test','disabled-fixture','CENTRAL_OFFICE_STAFF',false);
INSERT INTO stock_count(branch_id,recorded_by_user_id,counted_at,status)
SELECT b.id,u.id,(CURRENT_TIMESTAMP AT TIME ZONE 'UTC') - v.age,'SUBMITTED'
FROM branch b JOIN users u ON u.branch_id=b.id CROSS JOIN (VALUES(interval '3 days'),(interval '1 hour')) v(age);
INSERT INTO stock_count_item(stock_count_id,ingredient_id,quantity)
SELECT sc.id,i.id, CASE WHEN sc.counted_at > (CURRENT_TIMESTAMP AT TIME ZONE 'UTC')-interval '1 day' THEN v.qty ELSE v.oldqty END
FROM (VALUES ('MAIN','Rice',28,36),('MAIN','Tofu',3,7),('MAIN','Cooking oil',12,13),('MAIN','Garlic',0,2),('RIVER','Rice',14,19),('RIVER','Tofu',8,10),('RIVER','Cooking oil',4,6),('RIVER','Garlic',2,3),('CITY','Rice',32,30),('CITY','Tofu',4,9),('CITY','Cooking oil',9,12),('CITY','Garlic',6,8)) v(branch,ingredient,qty,oldqty) 
JOIN branch b ON b.code=v.branch JOIN stock_count sc ON sc.branch_id=b.id JOIN ingredient i ON i.name=v.ingredient;
INSERT INTO ingredient_request(branch_id,created_by_user_id,status,submitted_at,reviewed_by_user_id,reviewed_at)
SELECT b.id,u.id,v.status,(CURRENT_TIMESTAMP AT TIME ZONE 'UTC')-interval '2 hours',
CASE WHEN v.status='APPROVED' THEN (SELECT id FROM users WHERE email='office-recorder@example.test') END,
CASE WHEN v.status='APPROVED' THEN (CURRENT_TIMESTAMP AT TIME ZONE 'UTC')-interval '1 hour' END
FROM (VALUES('MAIN','SUBMITTED'),('CITY','SUBMITTED'),('RIVER','APPROVED')) v(code,status) JOIN branch b ON b.code=v.code JOIN users u ON u.branch_id=b.id;
INSERT INTO ingredient_request_item(ingredient_request_id,ingredient_id,requested_quantity,approved_quantity)
SELECT r.id,i.id,v.qty,v.approved FROM (VALUES('MAIN','Tofu',10,NULL::integer),('CITY','Garlic',5,NULL::integer),('RIVER','Rice',20,20)) v(code,ingredient,qty,approved) JOIN branch b ON b.code=v.code JOIN ingredient_request r ON r.branch_id=b.id JOIN ingredient i ON i.name=v.ingredient;
INSERT INTO warehouse_dispatch(ingredient_request_id,prepared_by_user_id,dispatched_at,note)
SELECT r.id,u.id,(CURRENT_TIMESTAMP AT TIME ZONE 'UTC')-interval '30 minutes','Fictional demo dispatch' FROM ingredient_request r CROSS JOIN users u WHERE r.status='APPROVED' AND u.email='warehouse-recorder@example.test';
INSERT INTO warehouse_dispatch_item(warehouse_dispatch_id,ingredient_id,approved_quantity,dispatched_quantity)
SELECT d.id,i.id,20,20 FROM warehouse_dispatch d CROSS JOIN ingredient i WHERE i.name='Rice';
-- Fictional prices and historical purchases, KRW; never in production migrations.
INSERT INTO ingredient_price(ingredient_id,unit_price,recorded_by_user_id)
SELECT i.id,v.price,(SELECT id FROM users WHERE email='office-recorder@example.test') FROM (VALUES('Rice',3500),('Tofu',4200),('Cooking oil',2600),('Garlic',7000)) v(name,price) JOIN ingredient i ON i.name=v.name;
INSERT INTO ingredient_purchase(request_key,branch_id,ingredient_id,quantity,unit_price,purchased_on,reference,recorded_by_user_id)
SELECT v.key::uuid,b.id,i.id,v.qty,v.price,(CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Seoul')::date-v.age,'FICTIONAL-'||v.code||'-'||i.id,(SELECT id FROM users WHERE email='office-recorder@example.test') FROM (VALUES ('00000000-0000-4000-8000-000000000001','MAIN','Rice',25,3400,0),('00000000-0000-4000-8000-000000000002','MAIN','Tofu',10,4000,0),('00000000-0000-4000-8000-000000000003','RIVER','Garlic',5,6800,1),('00000000-0000-4000-8000-000000000004','CITY','Cooking oil',15,2500,2)) v(key,code,ingredient,qty,price,age) JOIN branch b ON b.code=v.code JOIN ingredient i ON i.name=v.ingredient;
