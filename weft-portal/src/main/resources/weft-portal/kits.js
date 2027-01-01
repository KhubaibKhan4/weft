"use strict";
// Sample journeys are always drafts. No payment, booking or account API is called.
function weftKits() {
  const catalog = [
    ["E-commerce","Fieldwork","#285744","#a6e6ba","Olive canvas tote","$48","Organic cotton · 18 L","Standard shipping · Free","Catalog","Product","Bag","Order","View tote","Add to bag","Place sample order","Order received","products, inventory and checkout"],
    ["Fintech","Ledger","#354cad","#c5cbff","Everyday account","$2,485.20","Available balance","To Sam · $35.00","Accounts","Recipient","Review","Receipt","Send money","Review payment","Simulate transfer","Transfer simulated","verified accounts, authorization and transfers"],
    ["Food delivery","Saffron","#a83c16","#ffb599","Miso ramen","$16","Sesame, mushrooms and spring onion","Delivery · 25–35 min","Menu","Dish","Basket","Tracking","See dish","Add to basket","Simulate delivery","Kitchen confirmed","menus, delivery quotes and order status"],
    ["Fitness","Stride","#00696b","#81dfdf","Morning mobility","12 min","3 rounds · No equipment","Neck rolls · 30 s   /   Lunges · 45 s","Today","Routine","Workout","Summary","View session","Start workout","Complete routine","Session complete","workout plans and activity history"],
    ["Social","Circle","#91356b","#ffaada","Studio group","8 members","Maya shared a weekend photo walk","Maya · Meet by the station at nine?","Feed","Group","Conversation","Replies","View group","Read messages","Reply with a wave","Wave sent","profiles, group membership and messages"],
    ["Travel","Harbour","#38527d","#b5d2ff","Lisbon courtyard","€228","Two nights · Garden studio","14–16 June · 2 guests","Explore","Stay","Booking","Itinerary","View stay","Check dates","Simulate booking","Stay reserved","availability, rates and reservations"]
  ];
  return catalog.map(([category,name,light,dark,item,value,detail,note,a,b,c,d,next,add,finish,done,bindings]) => {
    const theme = {light:{primary:light,onPrimary:"#FFFFFF"},dark:{primary:dark,onPrimary:"#10201A"}};
    const state = {item,value,detail,note,quantity:1,checked:false,preference:"",memo:""};
    const component = (type,props) => ({type,props});
    const option = (label,options) => component("radioGroup",{bind:"preference",label,options});
    const check = label => component("checkbox",{label,bind:"checked"});
    const stat = (label,value,caption) => component("stat",{label,value,caption});
    const people = component("avatarGroup",{items:["Maya","Jules","Avery","Nora"].map(name=>({name}))});
    const extras = {
      Fieldwork:[component("rating",{value:4.5}),option("Color",["Olive","Sand","Ink"]),
        component("quantity",{bind:"quantity",label:"Bags",min:1,max:6}),stat("Shipping","3–5 days","Standard delivery")],
      Ledger:[component("chart",{kind:"bar",series:[{name:"Spending",values:[80,145,120,55,93,72,102]}],height:110}),
        component("listItem",{title:"Sam Rivera",subtitle:"Checking · 1042",overline:"Saved recipient"}),
        component("textField",{bind:"memo",label:"Payment note",placeholder:"Dinner"}),stat("Reference","TX-0104","Demo ledger")],
      Saffron:[component("rating",{value:5}),option("Spice",["Mild","Medium","Extra hot"]),
        check("Leave at the door"),component("stepper",{steps:["Received","Preparing","On the way"],current:1})],
      Stride:[stat("Weekly target","3 / 5","Two more sessions"),option("Pace",["Gentle","Steady","Brisk"]),
        check("Warm-up complete"),component("progress",{value:1})],
      Circle:[component("chatRow",{name:"Maya",message:"Photo walk on Saturday",time:"9:20",unread:2}),people,
        component("chatBubble",{name:"Jules",text:"I’ll bring my camera!",mine:false}),component("chatBubble",{text:"👋",mine:true})],
      Harbour:[component("rating",{value:4.5}),component("listItem",{title:"Alfama",subtitle:"6 min walk from the tram"}),
        check("Request a quiet room"),component("listItem",{title:"Check-in · 15:00",subtitle:"Check-out · 11:00"})]
    }[name];
    const text = (text,style="bodyLarge",color) => ({type:"text",props:{text,style,...(color ? {color} : {})}});
    const button = (text,route) => ({type:"button",modifier:{fillWidth:true},props:{text},on:{click:[{do:"navigate",args:{route,replace:route==="home"}}]}});
    const card = (...children) => ({type:"card",props:{spacing:10},animate:{enter:"fade"},modifier:{fillWidth:true,padding:12},children});
    const ids = ["home",b.toLowerCase(),c.toLowerCase(),d.toLowerCase()];
    const pages = [
      [a,card(text("{{item}}","titleLarge"),text("{{value}}","headlineLarge","primary"),text("{{detail}}")),next],
      [b,card(text("{{item}}","headlineSmall"),text("{{detail}}"),text("{{note}}","titleMedium","primary")),add],
      [c,card(text("{{note}}","titleLarge"),text("{{item}}"),text("{{value}}","headlineMedium","primary")),finish],
      [d,card(text(done,"headlineMedium","primary"),text("{{note}}"),text("Sample activity · No external changes")),"Return to " + a.toLowerCase()]
    ];
    const screens = pages.map(([title,body,cta],i) => {
      const id = ids[i];
      const children = [text(name + "   /   0" + (i+1),"labelLarge","primary"),text(title,"headlineLarge"),body,button(cta,ids[(i+1)%4])];
      body.children.push(extras[i]);
      if (name==="Fieldwork" && i===2) body.children.push(text("Subtotal · ${{quantity * 48}}","titleMedium"));
      if (i===1 || i===2) children.push({type:"button",props:{variant:"text",text:"Back"},on:{click:[{do:"back"}]}});
      return {id,document:{schema:1,id,state,theme,root:{type:"column",modifier:{padding:24,fillWidth:true},props:{spacing:18,scroll:true},children}}};
    });
    return {category,name,light,dark,item,value,bindings,screens,steps:pages.map(p=>p[0])};
  });
}
