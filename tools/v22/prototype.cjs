// Exercise the original offline design through its visible controls, without injecting demo state.
const { chromium } = require("playwright")
const path = require("node:path")
const { pathToFileURL } = require("node:url")
const fs = require("node:fs")
const base = path.resolve(__dirname, "../..")
const source = pathToFileURL(path.join(base, "docs/dev/proposals/gym-agent-v22.html")).href
const width = Number(process.env.VIEWPORT || 360)
const dest = path.join(base, "build", "prototype22", String(width))
fs.mkdirSync(dest, { recursive: true })
;(async () => {
  const browser = await chromium.launch({channel:"chrome", headless:true, chromiumSandbox:true})
  try {
    const page = await browser.newPage({ viewport:{width,height:740}, offline:true, locale:"zh-CN" })
    const errors=[]
    page.on("pageerror",error=>errors.push(error))
    page.setDefaultTimeout(3500)
    await page.goto(source)
    const controls = () => page.locator("#phone [data-a]:visible").evaluateAll(nodes => nodes.map(x=>x.dataset.a))
    for (const step of process.argv.slice(2)) {
      if(step.startsWith("@")) {
        await page.waitForTimeout(260)
        const name=step.slice(1)
        if(!/^[a-z0-9-]+$/.test(name)) throw Error(name)
        await page.screenshot({path:path.join(dest,name+".png")})
        console.log(name,(await controls()).join(" "))
      } else if(step === "reset") await page.reload()
      else if(step.startsWith("type:")) await page.getByLabel("消息",{exact:true}).fill(step.slice(5))
      else if(step === "send") await page.getByRole("button",{name:"发送",exact:true}).click()
      else if(step === "enter") await page.getByLabel("消息",{exact:true}).press("Enter")
      else if(step.startsWith("expect:")) await page.getByText(step.slice(7)).first().waitFor({state:"visible"})
      else if(step === "blank") {
        if(await page.getByRole("button",{name:"发送",exact:true}).isEnabled()) throw Error("blank enabled")
        if(await page.getByRole("dialog").count()) throw Error("unexpected sheet")
      }
      else if(step === "more") await page.getByText("更多训练操作",{exact:true}).click()
      else if(step === "openRecords") {
        const list=page.locator("#layer details").filter({hasText:"场训练明细"})
        await list.locator("summary").click()
        await list.locator("summary").evaluate(node=>node.scrollIntoView({block:"start"}))
      }
      else if(/^\d+$/.test(step)) await page.waitForTimeout(+step)
      else await page.locator('#phone [data-a="'+step+'"]:visible').first().click()
    }
    if(errors.length)throw errors[0]
  } finally { await browser.close() }
})().catch(e=>{console.error(e);process.exitCode=1})
