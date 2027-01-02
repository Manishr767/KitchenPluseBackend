"""Opt-in destructive fixture creation on a fresh LOCAL TEST database only. Never target production."""
import json, urllib.request, urllib.error, time, uuid, os
BASE='http://127.0.0.1:18085'
assert os.getenv('KITCHENPULSE_ASSISTANT_TEST_ONLY')=='yes', 'Run only against a disposable local database.'
count=0
def request(method,path,body=None,token=None,status=200):
 global count
 hdr={'Content-Type':'application/json'}
 if token:hdr['Authorization']='Bearer '+token
 data=None if body is None else json.dumps(body).encode()
 req=urllib.request.Request(BASE+path,data=data,headers=hdr,method=method)
 try:
  with urllib.request.urlopen(req,timeout=15) as r:code=r.status;raw=r.read()
 except urllib.error.HTTPError as e:code=e.code;raw=e.read()
 assert code==status, f'{method} {path} expected {status}, got {code}: {raw[:700]}'
 count+=1
 return json.loads(raw) if raw else None
def post(path,body=None,token=None,status=200):return request('POST',path,body,token,status)
def get(path,token=None,status=200):return request('GET',path,None,token,status)
def ask(q,token=None,expected=200,**filters):return post('/api/assistant/ask',dict(question=q,**filters),token,expected)
def login(email,pwd):return post('/api/auth/login',{'email':email,'password':pwd})['accessToken']
admin=login('admin@test.local','Admin-Pass-123')
assert get('/api/assistant/capabilities',admin)=={'readOnly':True,'geminiIntentEnabled':False,'deliveredTrackingAvailable':False}
uid=uuid.uuid4().hex[:6]
a=post('/api/branches',{'code':'AI'+uid,'name':'AI East '+uid,'address':'Fixture'},admin,201)['id'];b=post('/api/branches',{'code':'BI'+uid,'name':'AI West '+uid,'address':'Fixture'},admin,201)['id']
units=get('/api/units',admin);kg=next(x['id'] for x in units if x['symbol']=='kg');rice=post('/api/ingredients',{'name':'Rice '+uid,'stockUnitId':kg},admin,201)['id'];onion=post('/api/ingredients',{'name':'Onion '+uid,'stockUnitId':kg},admin,201)['id']
def user(role,branch=None):
 email=role.lower()+uuid.uuid4().hex[:6]+'@test.local';body={'name':role,'email':email,'password':'User-Pass-12345','role':role}
 if branch:body['branchId']=branch
 post('/api/users',body,admin,201);return login(email,body['password'])
sa=user('BRANCH_STAFF',a);sb=user('BRANCH_STAFF',b);office=user('CENTRAL_OFFICE_STAFF');warehouse=user('WAREHOUSE_MANAGER');driver=user('DELIVERY_PERSON')
def stock(token,branch,items):return post('/api/stock-counts',{'branchId':branch,'items':[{'ingredientId':i,'quantity':q} for i,q in items]},token,201)
stock(sa,a,[(rice,10),(onion,0)]);stock(sa,a,[(rice,3)]);stock(sb,b,[(rice,99)])
ask('Show stock',None,401)
assert ask('Show latest stock',sa,ingredientId=rice)['rows'][0]['quantity']==3
assert {x['quantity'] for x in ask('Show latest stock',admin,ingredientId=rice)['rows']}=={3,99}
assert ask('Show latest stock',sa,ingredientId=onion)['rows'][0]['quantity']==0 # omitted in newer count remains known
assert ask('Show stock history',sa,ingredientId=rice)['rows'][0]['quantity']==3
assert len(ask('Show stock history',sa,ingredientId=rice)['rows'])==2
assert ask('Compare latest stock counts',sa,ingredientId=rice)['rows'][0]['difference']==-7
assert ask('Stock below 5 kg',sa,ingredientId=rice)['rows'][0]['quantity']==3
assert ask('Out of stock',sa,ingredientId=onion)['rows'][0]['quantity']==0
assert 'no configured reorder' in ask('Which ingredients are running low?',sa)['answer'].lower()
assert ask('Delete stock records',sa)['intent']=='HELP'
assert ask('Show latest stock',sa,ingredientId=rice)['rows'][0]['quantity']==3
ask('Show stock',sa,403,branchId=b);ask('Show stock',driver,403)
assert ask('Ingredient catalog',driver,ingredientId=rice)['rows'][0]['ingredientId']==rice
req=post('/api/ingredient-requests',{'items':[{'ingredientId':rice,'quantity':8}]},sa,201)['id'];post(f'/api/ingredient-requests/{req}/submit',None,sa)
assert ask('Pending approval',sa,branchId=a)['rows'][0]['requestId']==req
assert req not in [r['requestId'] for r in ask('Pending approval',sb)['rows']]
post(f'/api/ingredient-requests/{req}/review',{'items':[{'ingredientId':rice,'approvedQuantity':7}]},office)
assert req not in [r['requestId'] for r in ask('Pending approval',office,ingredientId=rice)['rows']]
assert ask('Partially approved requests',office,ingredientId=rice)['rows'][0]['status']=='PARTIALLY_APPROVED'
post(f'/api/warehouse/requests/{req}/dispatch',{'items':[{'ingredientId':rice,'dispatchedQuantity':6}]},warehouse,201)
assert ask('Warehouse dispatch history',warehouse,branchId=a,ingredientId=rice)['rows'][0]['quantity']==6
assert 'does not mean delivered' in ask('Delivery status',admin,ingredientId=rice)['answer']
ask('Dispatch history',sa,403);ask('Dispatch history',office,403);ask('Dispatch history',driver,403)
ask('Show stock',sa,400,days=100);ask('x'*501,sa,400)
print(f'PASS {count} HTTP requests, including real PostgreSQL stock, history, unit thresholds, approvals, dispatch, access denials and mutation refusal.')
