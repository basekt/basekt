import { useState } from "react"
import { Download, RotateCcw, Trash2, X } from "lucide-react"
import { toast } from "sonner"
import type { AdminResource, BulkFailure } from "@wire"
import type { ListParams } from "@/api/client"
import { ErrorState } from "@/components/error-state"
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert"
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
  AlertDialogTrigger,
} from "@/components/ui/alert-dialog"
import { Button } from "@/components/ui/button"
import { humanize } from "@/lib/fields"
import { usePanel } from "@/panel"

/**
 * The bar over a list with records selected: how many, and a confirmed bulk delete. Where the resource keeps deleted
 * records, a delete moves them to its deleted records; there, with [deleted] set, the bar restores them or deletes them
 * for good instead. [onDone] gets the records the API refused, each with its reason.
 */
export function BulkActions({ resource, ids, deleted = false, onClear, onDone }: {
  resource: AdminResource
  ids: string[]
  deleted?: boolean
  onClear: () => void
  onDone: (failed: BulkFailure[], verb: BulkVerb) => void
}) {
  const { api } = usePanel()
  const [busy, setBusy] = useState(false)
  const [failure, setFailure] = useState<unknown>(null)
  const keeps = resource.deletedField != null
  const what = `${ids.length} ${ids.length === 1 ? "record" : "records"}`
  const from = humanize(resource.name).toLowerCase()

  const run = async (verb: BulkVerb) => {
    setBusy(true)
    setFailure(null)
    try {
      if (verb === "restored") {
        const result = await api.bulkRestore(resource.name, ids)
        if (result.restored.length > 0) toast.success(`Restored ${result.restored.length} of ${ids.length}.`)
        onDone(result.failed, verb)
      } else {
        const result = await api.bulkDelete(resource.name, ids, deleted)
        if (result.deleted.length > 0) toast.success(`Deleted ${result.deleted.length} of ${ids.length}${deleted ? " for good" : ""}.`)
        onDone(result.failed, verb)
      }
    } catch (error) {
      setFailure(error)
    } finally {
      setBusy(false)
    }
  }

  const label = deleted ? "Delete forever" : "Delete"
  return (
    <div className="grid gap-2">
      <div role="toolbar" aria-label="Selected records" className="flex flex-wrap items-center gap-2 rounded-md border bg-muted/40 px-3 py-2 text-sm">
        <span className="font-medium">{ids.length} selected</span>
        {deleted && (
          <Button variant="outline" size="sm" disabled={busy} onClick={() => run("restored")}>
            <RotateCcw /> Restore
          </Button>
        )}
        <AlertDialog>
          <AlertDialogTrigger asChild>
            <Button variant="destructive" size="sm" disabled={busy}>
              <Trash2 /> {label}
            </Button>
          </AlertDialogTrigger>
          <AlertDialogContent>
            <AlertDialogHeader>
              <AlertDialogTitle>{deleted ? `Delete ${what} forever?` : `Delete ${what}?`}</AlertDialogTitle>
              <AlertDialogDescription>
                {deleted
                  ? `This removes them from ${from} for good. It can't be undone.`
                  : keeps
                    ? `This moves them to the deleted ${from}, where they can be restored.`
                    : `This removes them from ${from}. It can't be undone.`}
              </AlertDialogDescription>
            </AlertDialogHeader>
            <AlertDialogFooter>
              <AlertDialogCancel>Cancel</AlertDialogCancel>
              <AlertDialogAction onClick={() => run("deleted")} className="bg-destructive text-white hover:bg-destructive/90">{label}</AlertDialogAction>
            </AlertDialogFooter>
          </AlertDialogContent>
        </AlertDialog>
        <Button variant="ghost" size="sm" onClick={onClear}>
          <X /> Clear
        </Button>
      </div>
      {failure != null && <ErrorState error={failure} />}
    </div>
  )
}

/** What a bulk action did to the records it didn't refuse. */
export type BulkVerb = "deleted" | "restored"

/** The records a bulk delete or restore left, each with the API's reason. */
export function BulkFailures({ failed, verb = "deleted", onDismiss }: { failed: BulkFailure[]; verb?: BulkVerb; onDismiss: () => void }) {
  return (
    <Alert variant="destructive">
      <AlertTitle>{failed.length} not {verb}</AlertTitle>
      <AlertDescription>
        <ul className="list-disc pl-4">
          {failed.map((f) => (
            <li key={f.id}>
              <span className="font-mono">{f.id}</span>: {f.error.message}
            </li>
          ))}
        </ul>
        <Button size="sm" variant="outline" className="mt-2" onClick={onDismiss}>
          Dismiss
        </Button>
      </AlertDescription>
    </Alert>
  )
}

/** Downloads the list as CSV, with its current search, sort and filters, sending the panel's credentials. */
export function ExportButton({ resource, params }: { resource: AdminResource; params: ListParams }) {
  const { api } = usePanel()
  const [busy, setBusy] = useState(false)
  const download = async () => {
    setBusy(true)
    try {
      const blob = await api.exportCsv(resource.name, params)
      const url = URL.createObjectURL(blob)
      const link = Object.assign(document.createElement("a"), { href: url, download: `${resource.name}.csv` })
      document.body.append(link)
      link.click()
      link.remove()
      setTimeout(() => URL.revokeObjectURL(url), 0)
    } catch (error) {
      toast.error(error instanceof Error ? error.message : "The export failed.")
    } finally {
      setBusy(false)
    }
  }
  return (
    <Button variant="outline" onClick={download} disabled={busy}>
      <Download /> Export CSV
    </Button>
  )
}
